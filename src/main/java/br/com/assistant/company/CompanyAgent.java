package br.com.assistant.company;

import br.com.assistant.conversation.Bill;
import br.com.assistant.conversation.CompanyService;
import br.com.assistant.conversation.CompanyUnavailableException;
import br.com.assistant.conversation.MissingDataException;
import br.com.assistant.conversation.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Conversa de verdade com o robô de atendimento da empresa pelo WhatsApp.
 *
 * Manda "Olá", espera a empresa terminar de falar, pergunta ao {@link AgentBrain} o que
 * responder e repete até a empresa entregar a conta. Se a empresa pedir algo que o cliente
 * ainda não deu, para e avisa ({@link MissingDataException}); quando o cliente responde, a
 * conversa continua de onde parou.
 *
 * <p>Privacidade: o agente só vê a conversa com os dados pessoais trocados por marcadores
 * ({@code {CPF}}); o valor real só entra na mensagem que vai para a empresa.
 *
 * <p>Há um WhatsApp só, então atende um cliente por vez: os outros esperam na fila.
 */
public class CompanyAgent implements CompanyService {

    private static final Logger log = LoggerFactory.getLogger(CompanyAgent.class);

    /** Silêncio que indica que a empresa terminou de mandar a sequência de mensagens. */
    static final Duration QUIET = Duration.ofSeconds(4);
    /** Tempo máximo esperando a empresa responder alguma coisa. */
    static final Duration FIRST_ANSWER = Duration.ofSeconds(60);
    /** Conversa parada há mais tempo que isso recomeça do zero. */
    private static final Duration STALE = Duration.ofMinutes(10);
    private static final int MAX_STEPS = 20;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Pattern CPF_LIKE = Pattern.compile("\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)}");

    private final String company;
    private final CompanyBridge bridge;
    private final AgentBrain brain;
    private final Duration quiet;
    private final Duration firstAnswer;

    private final BlockingQueue<String> inbox = new LinkedBlockingQueue<>();
    private final List<String> transcript = new ArrayList<>();
    private Service activeService;
    private Instant lastActivity = Instant.EPOCH;
    private boolean waitingForData;

    public CompanyAgent(String company, CompanyBridge bridge, AgentBrain brain) {
        this(company, bridge, brain, QUIET, FIRST_ANSWER);
    }

    /** Permite encurtar as esperas nos testes. */
    CompanyAgent(String company, CompanyBridge bridge, AgentBrain brain, Duration quiet, Duration firstAnswer) {
        this.company = company;
        this.bridge = bridge;
        this.brain = brain;
        this.quiet = quiet;
        this.firstAnswer = firstAnswer;
    }

    @Override
    public synchronized Bill fetch(String company, Service service, Map<String, String> data) {
        boolean resume = waitingForData && service == activeService
                && Duration.between(lastActivity, Instant.now()).compareTo(STALE) < 0;
        if (!resume) {
            start(service);
        }
        waitingForData = false;
        try {
            return converse(data, resume);
        } finally {
            if (!waitingForData) {
                bridge.detachAgent();
                activeService = null;
            }
        }
    }

    private void start(Service service) {
        transcript.clear();
        inbox.clear();
        activeService = service;
        bridge.attachAgent(inbox);
        say("Olá", Map.of());
    }

    private Bill converse(Map<String, String> data, boolean resume) {
        boolean listen = !resume; // ao retomar, a última pergunta da empresa já está na conversa
        for (int step = 0; step < MAX_STEPS; step++) {
            if (listen && !listen(data)) {
                throw new CompanyUnavailableException("a " + company + " não respondeu no WhatsApp");
            }
            listen = true;
            AgentDecision decision = decide(data);
            log.info("Agente {}: {} {}", company, decision.action(), describe(decision));
            switch (decision.action()) {
                case REPLY -> say(decision.text(), data);
                case NEED_DATA -> {
                    waitingForData = true;
                    lastActivity = Instant.now();
                    throw new MissingDataException(decision.field().isBlank() ? "dado pedido pela empresa" : decision.field());
                }
                case DONE -> {
                    return toBill(decision);
                }
                case FAIL -> throw new CompanyUnavailableException(
                        decision.text().isBlank() ? "a " + company + " não conseguiu atender" : decision.text());
                case WAIT -> { /* escuta de novo */ }
            }
        }
        throw new CompanyUnavailableException("a conversa com a " + company + " não chegou ao fim");
    }

    private AgentDecision decide(Map<String, String> data) {
        try {
            return brain.decide(company, activeService, List.copyOf(transcript), data.keySet());
        } catch (RuntimeException e) {
            throw new CompanyUnavailableException("a IA não conseguiu decidir a resposta: " + e.getMessage());
        }
    }

    /**
     * Junta o que a empresa mandou até ela ficar quieta por alguns segundos.
     *
     * @return false se a empresa não disse nada
     */
    private boolean listen(Map<String, String> data) {
        try {
            String first = inbox.poll(firstAnswer.toMillis(), TimeUnit.MILLISECONDS);
            if (first == null) {
                return false;
            }
            hear(first, data);
            String next;
            while ((next = inbox.poll(quiet.toMillis(), TimeUnit.MILLISECONDS)) != null) {
                hear(next, data);
            }
            lastActivity = Instant.now();
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void hear(String text, Map<String, String> data) {
        transcript.add("Empresa: " + mask(text, data));
    }

    /** Troca os marcadores pelos dados reais e manda para a empresa. */
    private void say(String text, Map<String, String> data) {
        transcript.add("Você: " + text);
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder real = new StringBuilder();
        while (m.find()) {
            String value = valueOf(m.group(1), data);
            m.appendReplacement(real, Matcher.quoteReplacement(value != null ? value : m.group()));
        }
        m.appendTail(real);
        bridge.sendAsAgent(real.toString());
        lastActivity = Instant.now();
    }

    private static String valueOf(String key, Map<String, String> data) {
        for (Map.Entry<String, String> entry : data.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key.strip())) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** Esconde do agente os dados do cliente que a empresa repetir. */
    static String mask(String text, Map<String, String> data) {
        String masked = text;
        for (Map.Entry<String, String> entry : data.entrySet()) {
            if (entry.getValue() != null && entry.getValue().length() >= 4) {
                masked = masked.replace(entry.getValue(), "{" + entry.getKey() + "}");
            }
        }
        return CPF_LIKE.matcher(masked).replaceAll("{CPF}");
    }

    private Bill toBill(AgentDecision decision) {
        BigDecimal amount = parseAmount(decision.amount());
        LocalDate due;
        try {
            due = decision.dueDate().isBlank() ? null : LocalDate.parse(decision.dueDate(), DATE);
        } catch (DateTimeParseException e) {
            due = null;
        }
        if (amount == null) {
            throw new CompanyUnavailableException("a " + company + " respondeu, mas não entendi o valor da conta");
        }
        return new Bill(company, amount, due, decision.note());
    }

    /** "R$ 1.234,56", "1234,56" ou "1234.56" viram 1234.56. */
    static BigDecimal parseAmount(String text) {
        if (text == null) {
            return null;
        }
        String digits = text.replaceAll("[^0-9,.]", "").replaceAll("^[.,]+|[.,]+$", "");
        if (digits.isEmpty()) {
            return null;
        }
        if (digits.contains(",")) {
            digits = digits.replace(".", "").replace(',', '.');
        }
        try {
            return new BigDecimal(digits);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String describe(AgentDecision d) {
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("texto", d.text());
        parts.put("dado", d.field());
        parts.put("valor", d.amount());
        parts.put("vencimento", d.dueDate());
        StringBuilder out = new StringBuilder();
        parts.forEach((k, v) -> {
            if (v != null && !v.isBlank()) {
                out.append(k).append("=\"").append(v).append("\" ");
            }
        });
        return out.toString().strip();
    }
}
