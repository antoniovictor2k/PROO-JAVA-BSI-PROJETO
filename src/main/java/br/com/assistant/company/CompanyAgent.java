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
    static final Duration QUIET = Duration.ofSeconds(6);
    /** Tempo máximo esperando a empresa responder alguma coisa. */
    static final Duration FIRST_ANSWER = Duration.ofSeconds(60);
    /** Conversa parada há mais tempo que isso recomeça do zero. */
    private static final Duration STALE = Duration.ofMinutes(10);
    private static final int MAX_STEPS = 20;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Pattern CPF_LIKE = Pattern.compile("\\d{3}\\.?\\d{3}\\.?\\d{3}-?\\d{2}");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)}");
    /** Linha de menu numerado: "5. Segunda via de Fatura", "*5* - Segunda via". */
    private static final Pattern MENU_LINE = Pattern.compile("(?m)^\\W*(\\d{1,2})\\W*[.)\\-–]\\s*\\*?(.+)$");
    /** A empresa não entendeu a última resposta. */
    private static final Pattern NOT_UNDERSTOOD = Pattern.compile(
            "não consegui identificar|não localizei uma opção|não entendi|opção inválida|não compreendi|não reconheci", Pattern.CASE_INSENSITIVE);
    /** Palavras que mostram que a empresa está pedindo alguma coisa. */
    /** Linha com os botões da mensagem, montada na leitura do WhatsApp: "Opções: [A] [B]". */
    private static final Pattern OPTIONS = Pattern.compile("Opções: ((?:\\[[^\\]]+\\] ?)+)");
    private static final Pattern OPTION = Pattern.compile("\\[([^\\]]+)\\]");
    /** Conversa aberta com a empresa há menos tempo que isso é continuada, sem novo "Olá". */
    private static final Duration OPEN_CHAT = Duration.ofMinutes(15);
    /** A empresa pergunta se quer continuar no mesmo atendimento. */
    private static final Pattern ANYTHING_ELSE = Pattern.compile(
            "mais alguma coisa|algo mais|em que mais|outra d[úu]vida", Pattern.CASE_INSENSITIVE);
    /** Botões que abrem link externo; nunca são escolhidos. */
    private static final Pattern LINK_LABEL = Pattern.compile(
            "saiba mais|acesse|abrir|ver site|link", Pattern.CASE_INSENSITIVE);
    /** Pesquisa de satisfação do fim do atendimento. */
    private static final Pattern SURVEY = Pattern.compile(
            "o que achou|satisfeit|avali|d[êe] uma nota|como foi o atendimento", Pattern.CASE_INSENSITIVE);
    /** A empresa encerrou o atendimento e é preciso começar outro. */
    private static final Pattern ENDED = Pattern.compile(
            "não consigo te ajudar com esse assunto|atendimento (foi )?encerrado|conversa (foi )?encerrada",
            Pattern.CASE_INSENSITIVE);
    /** A empresa disse que não há nada a pagar. */
    private static final Pattern NO_DEBT = Pattern.compile(
            "n[ãa]o (existem|existe|h[áa]|possui|tem) (contas|faturas|d[ée]bitos|pend[êe]ncias)[^.]*em aberto"
                    + "|nenhuma (conta|fatura)[^.]*em aberto|sem (contas|faturas|d[ée]bitos) em aberto",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PROTOCOL = Pattern.compile("protocolo[^0-9]{0,30}(\\d{5,})", Pattern.CASE_INSENSITIVE);
    private static final Pattern ASKING = Pattern.compile(
            "\\?|digite|informe|selecione|escolha|qual|envie|responda|opç", Pattern.CASE_INSENSITIVE);

    private final String company;
    private final CompanyBridge bridge;
    private final AgentBrain brain;
    private final Duration quiet;
    private final Duration firstAnswer;

    private final BlockingQueue<String> inbox = new LinkedBlockingQueue<>();
    private final List<String> transcript = new ArrayList<>();
    /** Mensagens da última leva da empresa, sem máscara (só para achar menus). */
    private final List<String> burst = new ArrayList<>();
    private final Lessons lessons;
    private String lastReply;
    private String lastPrompt = "";
    /** CPF da última conversa: outro CPF exige um atendimento novo na empresa. */
    private String lastCpf;
    private int restarts;
    /** Pedido de outro titular: o atendimento que a empresa ainda tem aberto precisa ser encerrado. */
    private boolean closeOldSession;
    private boolean reopening;
    private Service activeService;
    private Instant lastActivity = Instant.EPOCH;
    private boolean waitingForData;

    public CompanyAgent(String company, CompanyBridge bridge, AgentBrain brain) {
        this(company, bridge, brain, QUIET, FIRST_ANSWER, null);
    }

    /** @param lessonsFile onde o agente guarda o que aprendeu com a empresa (null = não guarda) */
    public CompanyAgent(String company, CompanyBridge bridge, AgentBrain brain, java.nio.file.Path lessonsFile) {
        this(company, bridge, brain, QUIET, FIRST_ANSWER, lessonsFile);
    }

    /** Permite encurtar as esperas nos testes. */
    CompanyAgent(String company, CompanyBridge bridge, AgentBrain brain, Duration quiet, Duration firstAnswer) {
        this(company, bridge, brain, quiet, firstAnswer, null);
    }

    CompanyAgent(String company, CompanyBridge bridge, AgentBrain brain, Duration quiet, Duration firstAnswer,
                 java.nio.file.Path lessonsFile) {
        this.lessons = new Lessons(lessonsFile);
        this.company = company;
        this.bridge = bridge;
        this.brain = brain;
        this.quiet = quiet;
        this.firstAnswer = firstAnswer;
    }

    @Override
    public synchronized Bill fetch(String company, Service service, Map<String, String> data) {
        String cpf = data.get(CPF);
        boolean sameHolder = lastCpf == null || java.util.Objects.equals(cpf, lastCpf);
        lastCpf = cpf;
        boolean resume = sameHolder && waitingForData && service == activeService
                && Duration.between(lastActivity, Instant.now()).compareTo(STALE) < 0;
        boolean continuing = resume || !start(service, data, sameHolder);
        waitingForData = false;
        try {
            return converse(data, continuing);
        } finally {
            if (!waitingForData) {
                bridge.forgetPending(); // o que a empresa disse já foi usado; o próximo pedido começa do zero
                bridge.detachAgent();
                activeService = null;
            }
        }
    }

    /**
     * Começa a conversa. Se a empresa já está esperando uma resposta (menu aberto, botões),
     * continua dali em vez de mandar outro "Olá".
     *
     * @return true se mandou "Olá" e precisa esperar a empresa responder
     */
    private boolean start(Service service, Map<String, String> data, boolean sameHolder) {
        transcript.clear();
        inbox.clear();
        burst.clear();
        lastReply = null;
        lastPrompt = "";
        restarts = 0;
        closeOldSession = true; // atendimento novo: nunca reaproveita o anterior (pode ser de outro CPF)
        reopening = false;
        activeService = service;
        bridge.attachAgent(inbox);
        List<String> pending = bridge.pendingFromCompany(OPEN_CHAT);
        String waiting = String.join("\n", pending);
        // Não continua um atendimento já encerrado nem um que era de outro CPF.
        boolean finished = NO_DEBT.matcher(waiting).find() || ENDED.matcher(waiting).find();
        if (sameHolder && !finished && !pending.isEmpty() && ASKING.matcher(waiting).find()) {
            log.info("Agente {}: a conversa já estava aberta, continuando de onde parou", company);
            pending.forEach(text -> hear(text, data));
            return false;
        }
        say("Olá", Map.of());
        return true;
    }

    private Bill converse(Map<String, String> data, boolean resume) {
        boolean listen = !resume; // ao retomar, a última pergunta da empresa já está na conversa
        for (int step = 0; step < MAX_STEPS; step++) {
            if (listen && !listen(data)) {
                throw new CompanyUnavailableException("a " + company + " não respondeu no WhatsApp");
            }
            listen = true;
            if (reopening) {
                listenMore(data); // o encerramento costuma vir em várias mensagens (campanha, pesquisa)
            }
            String heard = String.join("\n", burst);
            if (closeOldSession && ANYTHING_ELSE.matcher(heard).find()) {
                // Outro titular: "Posso ajudar com mais alguma coisa?" → Não. Com "Sim" a empresa
                // reaproveitaria o CPF do atendimento anterior.
                closeOldSession = false;
                reopening = true;
                String no = buttons(heard).stream()
                        .filter(b -> b.equalsIgnoreCase("Não") || b.equalsIgnoreCase("Nao"))
                        .findFirst().orElse(null);
                log.info("Agente {}: outro titular, encerrando o atendimento anterior", company);
                if (no != null) {
                    transcript.add("Você: [botão] " + no);
                    lastReply = no;
                    bridge.chooseOption(no);
                } else {
                    say("Não", data);
                }
                continue;
            }
            if (reopening && SURVEY.matcher(heard).find()) {
                // Pesquisa de satisfação no fim do atendimento: responde e espera a despedida.
                Map<String, String> grades = menu(heard);
                String grade = grades.entrySet().stream()
                        .filter(e -> e.getValue().toLowerCase().contains("muito satisfeito"))
                        .map(Map.Entry::getKey).findFirst()
                        .orElse(grades.isEmpty() ? "5" : grades.keySet().stream()
                                .max(java.util.Comparator.comparingInt(Integer::parseInt)).orElse("5"));
                log.info("Agente {}: respondendo a pesquisa de satisfação com {}", company, grade);
                say(grade, data);
                if (!listen(data)) {
                    burst.clear(); // sem despedida: segue para o "Olá"
                }
                heard = String.join("\n", burst);
            }
            if (reopening && menuChoice(heard, activeService) == null) {
                // Atendimento anterior encerrado: começa um novo, que vai pedir o CPF de novo.
                reopening = false;
                transcript.add("(atendimento anterior encerrado; começando um novo com Olá)");
                lastReply = null;
                say("Olá", data);
                continue;
            }
            reopening = false;
            if (ENDED.matcher(heard).find()) {
                // A empresa encerrou o atendimento: começa outro, até duas vezes.
                if (restarts++ >= 2) {
                    throw new CompanyUnavailableException("a " + company + " encerrou o atendimento sem entregar a conta");
                }
                log.info("Agente {}: a empresa encerrou o atendimento, começando outro", company);
                transcript.add("(a empresa encerrou o atendimento; começando um novo com Olá)");
                lastReply = null;
                say("Olá", data);
                continue;
            }
            if (lastReply != null && !"Olá".equals(lastReply) && NOT_UNDERSTOOD.matcher(heard).find()) {
                lessons.learn("quando a empresa disse \"" + snippet(lastPrompt) + "\", responder \"" + lastReply
                        + "\" não funcionou.");
            }
            lastPrompt = heard;
            if (NO_DEBT.matcher(heard).find()) {
                // Nada a pagar: entrega o resultado e encerra, sem seguir as ofertas da empresa.
                log.info("Agente {}: a empresa disse que não há contas em aberto", company);
                return new Bill(company, BigDecimal.ZERO, null, protocol());
            }
            String option = menuChoice(heard, activeService);
            if (option != null) {
                // Menu numerado com a opção do pedido: manda só o número, sem perguntar à IA.
                log.info("Agente {}: menu, opção {}", company, option);
                lessons.learn("no menu de opções, a " + activeService.spoken() + " é a opção " + option
                        + "; responda só com o número.");
                say(option, data);
                continue;
            }
            Map<String, String> items = menu(heard);
            if (items.size() >= 2 && buttons(heard).isEmpty()) {
                // Menu numerado sem opção conhecida para o pedido: a IA escolhe a mais adequada.
                String picked = askToChoose(heard, List.copyOf(items.values()), data);
                if (picked != null) {
                    String number = items.entrySet().stream().filter(e -> e.getValue().equals(picked))
                            .findFirst().map(Map.Entry::getKey).orElseThrow();
                    say(number, data);
                    continue;
                }
            }
            if (!ASKING.matcher(heard).find() && listenMore(data)) {
                // Só uma saudação ("Olá, sou a Clara"): o menu costuma vir logo depois.
                listen = false;
                continue;
            }
            AgentDecision decision = decide(data);
            log.info("Agente {}: {} {}", company, decision.action(), describe(decision));
            switch (decision.action()) {
                case REPLY -> answer(decision.text(), heard, data);
                case NEED_DATA -> {
                    String known = knownKey(decision.field(), data);
                    if (known != null) {
                        // A IA pediu algo que o cliente já deu: responde com o dado em vez de perguntar de novo.
                        answer("{" + known + "}", heard, data);
                        continue;
                    }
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
        List<String> context = new ArrayList<>();
        lessons.all().forEach(l -> context.add("Aprendizado: " + l));
        context.addAll(transcript);
        try {
            return brain.decide(company, activeService, context, data.keySet());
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
            burst.clear();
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

    /** Responde tocando no botão certo, se a empresa mandou botões; senão escreve. */
    private void answer(String text, String heard, Map<String, String> data) {
        String label = optionFor(text, heard);
        List<String> buttons = buttons(heard);
        if (label == null && !buttons.isEmpty()) {
            // A resposta não bate com nenhum botão: a IA escolhe o mais adequado ao pedido.
            label = askToChoose(heard, buttons, data);
        }
        if (label == null) {
            say(text, data);
            return;
        }
        if (!label.equalsIgnoreCase(text.strip())) {
            lessons.learn("quando houver botões, responda com o texto completo do botão (ex.: \"" + label
                    + "\"), não só uma parte.");
        }
        log.info("Agente {}: botão \"{}\"", company, label);
        transcript.add("Você: [botão] " + label);
        lastReply = label;
        bridge.chooseOption(label);
        lastActivity = Instant.now();
    }

    /** Número de protocolo que a empresa informou nesta conversa, ou "". */
    private String protocol() {
        String found = "";
        for (String line : transcript) {
            Matcher m = PROTOCOL.matcher(line);
            if (m.find()) {
                found = "Protocolo: " + m.group(1);
            }
        }
        return found;
    }

    private static String snippet(String text) {
        String line = text == null ? "" : text.strip().split("\n", 2)[0];
        return line.length() > 80 ? line.substring(0, 80) + "..." : line;
    }

    /** O botão que corresponde à resposta ("CPF" → "CPF ou CNPJ"), ou null. */
    static String optionFor(String reply, String heard) {
        if (reply == null || reply.isBlank()) {
            return null;
        }
        reply = reply.replaceAll("[{}]", ""); // "{CPF}" também escolhe o botão "CPF ou CNPJ"
        List<String> labels = buttons(heard);
        String wanted = reply.strip().toLowerCase();
        for (String label : labels) {
            if (label.equalsIgnoreCase(wanted)) {
                return label;
            }
        }
        for (String label : labels) {
            String l = label.toLowerCase();
            if (wanted.length() >= 2 && (l.contains(wanted) || wanted.contains(l))) {
                return label;
            }
        }
        return null;
    }

    /** Textos dos botões da última mensagem com botões ("Opções: [A] [B]"). */
    static List<String> buttons(String heard) {
        Matcher line = OPTIONS.matcher(heard);
        String last = null;
        while (line.find()) {
            last = line.group(1);
        }
        List<String> labels = new ArrayList<>();
        if (last != null) {
            Matcher m = OPTION.matcher(last);
            while (m.find()) {
                String label = m.group(1).strip();
                if (!LINK_LABEL.matcher(label).find()) { // "Saiba mais" abre site: não é resposta
                    labels.add(label);
                }
            }
        }
        return labels;
    }

    /** Opções de um menu numerado, na ordem: número → texto. */
    static Map<String, String> menu(String heard) {
        Map<String, String> items = new LinkedHashMap<>();
        Matcher m = MENU_LINE.matcher(heard);
        while (m.find()) {
            items.put(m.group(1), m.group(2).replaceAll("[*,]+$", "").replace("*", "").strip());
        }
        return items;
    }

    /** Pergunta à IA qual das opções serve melhor ao pedido; null se ela não souber. */
    private String askToChoose(String heard, List<String> options, Map<String, String> data) {
        try {
            String picked = brain.choose(company, activeService, mask(heard, data), options);
            if (picked != null && options.contains(picked)) {
                log.info("Agente {}: a IA escolheu a opção \"{}\"", company, picked);
                return picked;
            }
        } catch (RuntimeException e) {
            log.warn("Agente {}: a IA não conseguiu escolher a opção: {}", company, e.getMessage());
        }
        return null;
    }

    /** Espera um pouco mais por mensagens que completam a última leva. */
    private boolean listenMore(Map<String, String> data) {
        try {
            String next = inbox.poll(quiet.toMillis() * 2, TimeUnit.MILLISECONDS);
            if (next == null) {
                return false;
            }
            hear(next, data);
            while ((next = inbox.poll(quiet.toMillis(), TimeUnit.MILLISECONDS)) != null) {
                hear(next, data);
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Número da opção do menu que corresponde ao serviço, ou null se não há menu com ela. */
    static String menuChoice(String text, Service service) {
        if (service == null) {
            return null;
        }
        List<String> keys = switch (service) {
            case SECOND_COPY -> List.of("segunda via", "2ª via", "2a via");
            case DEBTS -> List.of("débito", "debito");
        };
        Matcher m = MENU_LINE.matcher(text);
        while (m.find()) {
            String label = m.group(2).toLowerCase();
            if (keys.stream().anyMatch(label::contains)) {
                return m.group(1);
            }
        }
        return null;
    }

    private void hear(String text, Map<String, String> data) {
        burst.add(text);
        transcript.add("Empresa: " + mask(text, data));
    }

    /** Troca os marcadores pelos dados reais e manda para a empresa. */
    private void say(String text, Map<String, String> data) {
        transcript.add("Você: " + text);
        lastReply = text;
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

    /** Chave de {@code data} que corresponde ao campo pedido ("cpf do titular" casa com "CPF"). */
    static String knownKey(String field, Map<String, String> data) {
        if (field == null || field.isBlank()) {
            return null;
        }
        String wanted = field.strip().toLowerCase();
        for (String key : data.keySet()) {
            String k = key.toLowerCase();
            if (wanted.equals(k) || wanted.contains(k) || k.contains(wanted)) {
                return key;
            }
        }
        return null;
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
