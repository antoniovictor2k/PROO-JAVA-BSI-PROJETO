package br.com.assistant.messaging.selenium;

import br.com.assistant.config.Browser;
import br.com.assistant.messaging.MessageListener;
import br.com.assistant.messaging.MessagingException;
import br.com.assistant.messaging.MessagingGateway;
import org.openqa.selenium.NoSuchSessionException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Conexão com o WhatsApp controlando o WhatsApp Web pelo Selenium.
 *
 * Fluxo: abre o navegador -> mostra o QR Code no terminal (só na primeira vez) ->
 * abre a conversa com o próprio número -> lê as mensagens novas a cada segundo ->
 * entrega ao listener -> responde digitando na caixa de mensagem.
 */
public class SeleniumWhatsAppClient implements MessagingGateway {

    private static final Logger log = LoggerFactory.getLogger(SeleniumWhatsAppClient.class);

    private static final Duration POLL_INTERVAL = Duration.ofSeconds(1);
    private static final Duration LOGIN_TIMEOUT = Duration.ofMinutes(5);
    private static final int MESSAGES_PER_READ = 30;
    private static final int MAX_SEEN_IDS = 1_000;
    private static final Duration HISTORY_LOAD_TIMEOUT = Duration.ofSeconds(15);
    private static final int STABLE_READS_REQUIRED = 3;

    private final Browser browser;
    private final Path sessionDir;
    private final String selfNumber;
    private final Function<WebDriver, WhatsAppWebPage> pageFactory;
    private final boolean headless;

    // IDs já processados (os mais antigos são descartados ao passar do limite)
    private final Set<String> seenIds = Collections.newSetFromMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_SEEN_IDS;
        }
    });

    private WebDriver driver;
    private WhatsAppWebPage page;
    private String openChatNumber;

    public SeleniumWhatsAppClient(Browser browser, Path sessionDir, String selfNumber) {
        this(browser, sessionDir, selfNumber, false);
    }

    public SeleniumWhatsAppClient(Browser browser, Path sessionDir, String selfNumber, boolean headless) {
        this(browser, sessionDir, selfNumber, WhatsAppWebPage::new, headless);
    }

    /** Permite trocar a página (usado nos testes com uma página falsa). */
    SeleniumWhatsAppClient(Browser browser, Path sessionDir, String selfNumber,
                           Function<WebDriver, WhatsAppWebPage> pageFactory) {
        this(browser, sessionDir, selfNumber, pageFactory, false);
    }

    SeleniumWhatsAppClient(Browser browser, Path sessionDir, String selfNumber,
                           Function<WebDriver, WhatsAppWebPage> pageFactory, boolean headless) {
        this.headless = headless;
        this.browser = browser;
        this.sessionDir = sessionDir;
        this.selfNumber = selfNumber;
        this.pageFactory = pageFactory;
    }

    /**
     * Abre o WhatsApp Web e fica lendo mensagens até o programa ser encerrado (Ctrl+C)
     * ou o navegador ser fechado.
     */
    public void run(MessageListener listener) {
        Path profileDir = sessionDir.resolve(browser.name().toLowerCase(Locale.ROOT));
        log.info("Abrindo o {} (perfil em {})...", browser, profileDir.toAbsolutePath());
        driver = BrowserFactory.create(browser, profileDir, headless);
        Runtime.getRuntime().addShutdownHook(new Thread(this::close));

        try {
            page = pageFactory.apply(driver);
            page.open();
            waitForLogin();
            openSelfChat();
            markCurrentMessagesAsSeen();
            log.info("Bot pronto! Mande /ping na conversa com você mesmo.");
            pollMessages(listener);
        } finally {
            close();
        }
    }

    @Override
    public void sendText(String toNumber, String text) {
        if (page == null) {
            throw new MessagingException("WhatsApp Web ainda não foi aberto");
        }
        try {
            if (!toNumber.equals(openChatNumber)) {
                openChat(toNumber);
            }
            page.send(text);
            log.info("Mensagem enviada para {}", toNumber);
        } catch (WebDriverException e) {
            throw new MessagingException("Falha ao enviar mensagem para " + toNumber, e);
        } finally {
            if (!selfNumber.equals(openChatNumber)) {
                openSelfChat(); // volta a observar a conversa com você mesmo
            }
        }
    }

    private void waitForLogin() {
        Instant deadline = Instant.now().plus(LOGIN_TIMEOUT);
        String lastQr = null;

        while (!page.isLoggedIn()) {
            if (Instant.now().isAfter(deadline)) {
                throw new MessagingException("Tempo esgotado esperando a leitura do QR Code");
            }
            String qr = page.readQrCode().orElse(null);
            if (qr != null && !qr.equals(lastQr)) {
                lastQr = qr;
                log.info("Escaneie o QR Code: WhatsApp > Aparelhos conectados > Conectar um aparelho");
                QrCodeTerminal.print(qr, System.out);
                log.info("(O QR Code também aparece na janela do navegador. Ele muda a cada ~20 segundos.)");
            }
            sleep(POLL_INTERVAL);
        }
        log.info("WhatsApp Web conectado!");
    }

    private void openSelfChat() {
        openChat(selfNumber);
    }

    private void openChat(String number) {
        page.openChat(number);
        openChatNumber = number;
    }

    /** Mensagens que já estavam na conversa ao iniciar não são tratadas como comandos novos. */
    private void markCurrentMessagesAsSeen() {
        // O histórico da conversa carrega aos poucos depois que a página abre.
        // Espera a lista de mensagens parar de mudar (ou o tempo limite) antes de marcar tudo como visto.
        Instant deadline = Instant.now().plus(HISTORY_LOAD_TIMEOUT);
        List<String> previous = List.of();
        int stableReads = 0;
        while (Instant.now().isBefore(deadline)) {
            List<String> current = readIdsSafely();
            current.forEach(seenIds::add);
            if (!current.isEmpty() && current.equals(previous)) {
                if (++stableReads >= STABLE_READS_REQUIRED) {
                    break;
                }
            } else {
                stableReads = 0;
            }
            previous = current;
            sleep(POLL_INTERVAL);
        }
        log.debug("{} mensagens antigas ignoradas", seenIds.size());
    }

    private List<String> readIdsSafely() {
        try {
            return page.readLastMessages(MESSAGES_PER_READ).stream().map(WebMessage::dataId).toList();
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    private void pollMessages(MessageListener listener) {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                for (WebMessage message : page.readLastMessages(MESSAGES_PER_READ)) {
                    if (seenIds.add(message.dataId())) {
                        deliver(message, openChatNumber, listener);
                    }
                }
            } catch (NoSuchSessionException e) {
                log.error("O navegador foi fechado. Encerrando o bot.");
                return;
            } catch (WebDriverException e) {
                // A página pode estar se atualizando; tenta de novo no próximo ciclo
                log.debug("Falha temporária ao ler mensagens: {}", e.getMessage());
            }
            sleep(POLL_INTERVAL);
        }
    }

    private static void deliver(WebMessage message, String chatNumber, MessageListener listener) {
        try {
            listener.onMessage(message.toIncomingMessage(chatNumber));
        } catch (RuntimeException e) {
            log.error("Erro ao processar mensagem {}", message.dataId(), e);
        }
    }

    private synchronized void close() {
        if (driver != null) {
            try {
                driver.quit();
            } catch (WebDriverException ignored) {
                // navegador já estava fechado
            }
            driver = null;
        }
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
