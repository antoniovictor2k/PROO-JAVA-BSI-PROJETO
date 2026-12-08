package br.com.assistant.company;

import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessageListener;
import br.com.assistant.messaging.MessagingGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Ponte entre o cliente (Telegram) e o robô de atendimento de uma empresa (WhatsApp).
 *
 * O que o cliente manda com o comando da empresa vai para o WhatsApp dela; o que ela responde
 * volta para o cliente que fez o último pedido. Toda a conversa fica registrada num arquivo,
 * para depois automatizar o roteiro da empresa.
 *
 * <p>É também o ouvinte da conversa com a empresa no WhatsApp (padrão Observer).
 */
public class CompanyBridge implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(CompanyBridge.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int REMEMBERED_SENDS = 20;

    private final String company;
    private final String companyNumber;
    private final MessagingGateway whatsapp;
    private final MessagingGateway clients;
    private final Path transcript;
    private final Deque<String> recentSends = new ArrayDeque<>();
    private volatile String requester;
    /** O que a empresa mandou desde a nossa última mensagem (para continuar uma conversa aberta). */
    private final java.util.List<String> sinceLastSend = new java.util.ArrayList<>();
    private volatile java.time.Instant lastFromCompany = java.time.Instant.EPOCH;
    /** Caixa de entrada do agente; enquanto houver uma, as respostas da empresa vão para ele. */
    private volatile java.util.concurrent.BlockingQueue<String> agentInbox;

    /**
     * @param company       nome da empresa (ex.: Equatorial)
     * @param companyNumber WhatsApp da empresa (55 + DDD + número)
     * @param whatsapp      canal com a empresa
     * @param clients       canal com os clientes (Telegram)
     * @param transcript    arquivo onde a conversa fica registrada; null não registra
     */
    public CompanyBridge(String company, String companyNumber, MessagingGateway whatsapp,
                         MessagingGateway clients, Path transcript) {
        this.company = company;
        this.companyNumber = companyNumber;
        this.whatsapp = whatsapp;
        this.clients = clients;
        this.transcript = transcript;
    }

    public String company() {
        return company;
    }

    /** Manda o texto para a empresa; as respostas voltam para {@code requesterChat}. */
    public void send(String requesterChat, String text) {
        requester = requesterChat;
        remember(text);
        forgetPending();
        record("Cliente -> " + company, text);
        whatsapp.sendText(companyNumber, text);
    }

    /** O agente passa a receber as respostas da empresa, em vez do cliente. */
    public void attachAgent(java.util.concurrent.BlockingQueue<String> inbox) {
        this.agentInbox = inbox;
    }

    public void detachAgent() {
        this.agentInbox = null;
    }

    /**
     * O que a empresa mandou e ainda não respondemos, se for recente: o agente continua dali
     * em vez de começar com outro "Olá". Depois de reiniciar o bot, lê da tela do WhatsApp.
     */
    public java.util.List<String> pendingFromCompany(java.time.Duration within) {
        synchronized (sinceLastSend) {
            if (!sinceLastSend.isEmpty()) {
                boolean fresh = java.time.Duration.between(lastFromCompany, java.time.Instant.now())
                        .compareTo(within) < 0;
                return fresh ? java.util.List.copyOf(sinceLastSend) : java.util.List.of();
            }
        }
        return whatsapp.recentIncoming(companyNumber, 15);
    }

    /** Toca no botão da empresa; se não der, escreve o texto completo do botão. */
    public void chooseOption(String label) {
        remember(label);
        forgetPending();
        record("Tonhão -> " + company, "[botão] " + label);
        if (!whatsapp.clickOption(companyNumber, label)) {
            whatsapp.sendText(companyNumber, label);
        }
    }

    private void forgetPending() {
        synchronized (sinceLastSend) {
            sinceLastSend.clear();
        }
    }

    /** Mensagem do agente para a empresa. */
    public void sendAsAgent(String text) {
        remember(text);
        forgetPending();
        record("Tonhão -> " + company, text);
        whatsapp.sendText(companyNumber, text);
    }

    private void remember(String text) {
        synchronized (recentSends) {
            recentSends.addLast(normalize(text));
            if (recentSends.size() > REMEMBERED_SENDS) {
                recentSends.removeFirst();
            }
        }
    }

    /** Mensagem nova na conversa com a empresa: vai para o agente ou para o cliente. */
    @Override
    public void onMessage(IncomingMessage message) {
        String text = message.hasText() ? message.text().strip()
                : message.voice() ? "[a empresa mandou um áudio]"
                : "[a empresa mandou algo sem texto: botão, imagem ou arquivo]";
        if (message.fromMe() || isOurOwn(text)) {
            return; // o que nós mesmos mandamos, lido de volta
        }
        synchronized (sinceLastSend) {
            sinceLastSend.add(text);
            lastFromCompany = java.time.Instant.now();
        }
        java.util.concurrent.BlockingQueue<String> inbox = agentInbox;
        if (inbox != null) {
            record(company + " -> Tonhão", text);
            inbox.offer(text);
            return;
        }
        record(company + " -> Cliente", text);
        String target = requester;
        if (target == null) {
            log.info("{} escreveu, mas ninguém pediu nada ainda: \"{}\"", company, text);
            return;
        }
        clients.sendText(target, "🏢 *" + company + "*\n" + text);
    }

    private boolean isOurOwn(String text) {
        synchronized (recentSends) {
            return recentSends.contains(normalize(text));
        }
    }

    private static String normalize(String text) {
        return text == null ? "" : text.replaceAll("[*_~]", "").replaceAll("\s+", " ").strip();
    }

    /** Registra a conversa no log e no arquivo, que vira a base do roteiro automático. */
    private void record(String direction, String text) {
        log.info("Ponte {}: {}", direction, text.replace('\n', ' '));
        if (transcript == null) {
            return;
        }
        String entry = "[" + LocalDateTime.now().format(TIME) + "] " + direction + ":\n" + text + "\n\n";
        try {
            Files.createDirectories(transcript.getParent());
            Files.writeString(transcript, entry, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("Não consegui registrar a conversa em {}: {}", transcript, e.getMessage());
        }
    }
}
