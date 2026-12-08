package br.com.assistant.messaging.selenium;

import br.com.assistant.config.Browser;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConversionException;
import br.com.assistant.messaging.AudioConverter;
import br.com.assistant.messaging.MessageListener;
import br.com.assistant.messaging.MessagingException;
import br.com.assistant.messaging.MessagingGateway;
import br.com.assistant.messaging.OggOpusWriter;
import org.openqa.selenium.NoSuchSessionException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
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
public class SeleniumWhatsAppClient implements MessagingGateway, AudioConverter {

    private static final Logger log = LoggerFactory.getLogger(SeleniumWhatsAppClient.class);

    private static final Duration POLL_INTERVAL = Duration.ofMillis(500);
    private static final Duration LOGIN_TIMEOUT = Duration.ofMinutes(5);
    private static final int MESSAGES_PER_READ = 30;
    private static final int MAX_SEEN_IDS = 1_000;
    private static final Duration HISTORY_LOAD_TIMEOUT = Duration.ofSeconds(30);
    private static final int STABLE_READS_REQUIRED = 5;
    private static final Duration AUDIO_DOWNLOAD_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration AUDIO_CONVERT_TIMEOUT = Duration.ofSeconds(60);
    /** Por quanto tempo um áudio enviado pode reaparecer com outro id. */
    private static final Duration OWN_AUDIO_WINDOW = Duration.ofMinutes(2);

    /** Áudio enviado pelo bot: os ids que o balão tinha logo depois do envio. */
    private record OwnAudio(Set<String> ids, Instant sentAt) { }

    private final Deque<OwnAudio> ownAudios = new ArrayDeque<>();
    /** Taxa do Opus gerado: 32 kbit/s deixa a voz limpa e o arquivo pequeno. */
    private static final int OPUS_BITRATE = 32_000;

    private final Browser browser;
    private final Path sessionDir;
    private final String selfNumber;
    private final Function<WebDriver, WhatsAppWebPage> pageFactory;
    private final boolean headless;
    private boolean domDumpEnabled;
    private String lastReadError;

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

    /** Liga o modo diagnóstico: grava o HTML da conversa em session/dom-dump.html. */
    public void enableDomDump(boolean enabled) {
        this.domDumpEnabled = enabled;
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
            loadSeenIds();
            markCurrentMessagesAsSeen();
            saveSeenIds();
            dumpDomIfEnabled();
            runReadyTask();
            log.info("Bot pronto! Mande /ping na conversa com você mesmo.");
            pollMessages(listener);
        } finally {
            close();
        }
    }

    @Override
    public synchronized void sendText(String toNumber, String text) {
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
            log.error("Falha ao enviar mensagem para {}: {}", toNumber, firstLine(e.getMessage()));
            throw new MessagingException("Falha ao enviar mensagem para " + toNumber, e);
        } finally {
            if (!selfNumber.equals(openChatNumber)) {
                openSelfChat(); // volta a observar a conversa com você mesmo
            }
        }
    }

    @Override
    public synchronized boolean clickOption(String toNumber, String label) {
        if (page == null || !toNumber.equals(openChatNumber)) {
            return false;
        }
        if (LINK_LABEL.matcher(label).find()) {
            log.warn("Ignorando o botão \"{}\": ele abre um link externo", label);
            return false;
        }
        String whatsappTab = driver.getWindowHandle();
        try {
            boolean clicked = page.clickOption(label);
            log.info("Botão \"{}\" {}", label, clicked ? "tocado" : "não encontrado");
            return clicked;
        } catch (WebDriverException e) {
            log.warn("Falha ao tocar no botão \"{}\": {}", label, firstLine(e.getMessage()));
            return false;
        } finally {
            backToWhatsApp(whatsappTab);
        }
    }

    /** Botões que levam para fora do WhatsApp; o bot nunca toca neles. */
    private static final java.util.regex.Pattern LINK_LABEL = java.util.regex.Pattern.compile(
            "saiba mais|acesse|abrir|ver site|link", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** Se um clique abriu outra aba ou saiu do WhatsApp, fecha e volta para a conversa. */
    private void backToWhatsApp(String whatsappTab) {
        try {
            for (String handle : driver.getWindowHandles()) {
                if (!handle.equals(whatsappTab)) {
                    driver.switchTo().window(handle).close();
                    log.warn("Fechei uma aba aberta por engano");
                }
            }
            driver.switchTo().window(whatsappTab);
            String url = driver.getCurrentUrl();
            if (url == null || !url.contains("web.whatsapp.com")) {
                log.warn("O WhatsApp saiu da página ({}); voltando para a conversa", url);
                openChat(openChatNumber);
            }
        } catch (WebDriverException e) {
            log.warn("Não consegui voltar para a aba do WhatsApp: {}", firstLine(e.getMessage()));
        }
    }

    @Override
    public synchronized List<String> recentIncoming(String number, int count) {
        if (page == null || !number.equals(openChatNumber)) {
            return List.of();
        }
        try {
            List<String> since = new ArrayList<>();
            for (WebMessage m : page.readLastMessages(count)) {
                if (m.outgoing()) {
                    since.clear(); // só o que veio depois da nossa última mensagem
                } else if (m.text() != null && !m.text().isBlank()) {
                    since.add(m.text());
                }
            }
            return since;
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    @Override
    public synchronized void sendAudio(String toNumber, AudioAttachment audio) {
        if (page == null) {
            throw new MessagingException("WhatsApp Web ainda não foi aberto");
        }
        Path file = null;
        Instant started = Instant.now();
        try {
            file = writeToDisk(playable(audio));
            if (!toNumber.equals(openChatNumber)) {
                openChat(toNumber);
            }
            Set<String> created = page.sendAudioFile(file);
            // Na conversa com você mesmo, o áudio do bot voltaria como "mensagem de voz nova"
            // e seria transcrito e respondido, em loop. Marcar como visto corta isso na raiz.
            seenIds.addAll(created);
            saveSeenIds();
            ownAudios.add(new OwnAudio(Set.copyOf(created), Instant.now()));
            log.info("Áudio enviado para {} ({} bytes, {}) em {} ms", toNumber, audio.data().length,
                    audio.baseMimeType(), Duration.between(started, Instant.now()).toMillis());
        } catch (WebDriverException e) {
            // O áudio pode ter saído mesmo com o erro: sem saber o id, o próximo áudio "meu"
            // que aparecer logo em seguida é tratado como dele.
            ownAudios.add(new OwnAudio(Set.of(), Instant.now()));
            log.error("Falha ao enviar áudio para {}: {}", toNumber, firstLine(e.getMessage()));
            throw new MessagingException("Falha ao enviar áudio para " + toNumber, e);
        } finally {
            deleteQuietly(file);
            if (!selfNumber.equals(openChatNumber)) {
                openSelfChat();
            }
        }
    }

    /**
     * Garante um formato que o WhatsApp toca como áudio.
     *
     * WAV escolhido pelo item "Áudio" é descartado em silêncio. Então o WAV é codificado em
     * Opus pelo próprio navegador (WebCodecs) e embalado em OGG, o formato das mensagens de voz.
     * Se o navegador não conseguir, segue o WAV mesmo, que vai como documento.
     */
    private AudioAttachment playable(AudioAttachment audio) {
        String type = audio.baseMimeType();
        if (!"audio/wav".equals(type) && !"audio/x-wav".equals(type)) {
            return audio;
        }
        // A mesma fala gera sempre o mesmo WAV: a conversão fica guardada em disco e as falas
        // fixas do roteiro (boas-vindas, despedida...) saem prontas, sem passar pelo navegador.
        Path cached = sessionDir.resolve("audio-cache").resolve(sha256(audio.data()) + ".ogg");
        try {
            if (Files.isRegularFile(cached)) {
                return new AudioAttachment(Files.readAllBytes(cached), "audio/ogg; codecs=opus");
            }
        } catch (IOException e) {
            log.debug("Não consegui ler o áudio pronto {}", cached);
        }
        try {
            List<byte[]> packets = page.encodeOpus(audio, OPUS_BITRATE, AUDIO_CONVERT_TIMEOUT);
            byte[] ogg = OggOpusWriter.write(packets, 1);
            log.debug("Áudio convertido para OGG/Opus: {} bytes (WAV) -> {} bytes", audio.data().length, ogg.length);
            try {
                Files.createDirectories(cached.getParent());
                Files.write(cached, ogg);
            } catch (IOException e) {
                log.debug("Não consegui guardar o áudio pronto {}", cached);
            }
            return new AudioAttachment(ogg, "audio/ogg; codecs=opus");
        } catch (AudioConversionException | IllegalArgumentException e) {
            log.warn("Não consegui converter o áudio para OGG ({}); vai como documento WAV", e.getMessage());
            return audio;
        }
    }

    /** Tarefas que rodam uma vez, quando o WhatsApp Web está aberto e antes de ler mensagens. */
    private final List<Runnable> readyTasks = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Agenda uma tarefa para quando a página estiver pronta (ex.: preparar os áudios fixos). */
    public void whenReady(Runnable task) {
        readyTasks.add(task);
    }

    private void runReadyTask() {
        for (Runnable task : readyTasks) {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.warn("Falha na preparação inicial: {}", e.getMessage());
            }
        }
    }

    /** Converte para OGG/Opus pelo navegador (usado pelo canal do Telegram). */
    @Override
    public synchronized AudioAttachment toOggOpus(AudioAttachment source) {
        if (page == null) {
            throw new AudioConversionException("WhatsApp Web ainda não foi aberto");
        }
        AudioAttachment ogg = playable(source);
        if (!"audio/ogg".equals(ogg.baseMimeType())) {
            throw new AudioConversionException("o navegador não converteu o áudio para OGG/Opus");
        }
        return ogg;
    }

    /**
     * Converte de antemão os áudios para o formato do WhatsApp e guarda o resultado, para a
     * resposta sair sem esperar a conversão.
     *
     * @return quantos ficaram prontos
     */
    public synchronized int prepareAudios(java.util.Collection<AudioAttachment> audios) {
        int ready = 0;
        for (AudioAttachment audio : audios) {
            if ("audio/ogg".equals(playable(audio).baseMimeType())) {
                ready++;
            }
        }
        return ready;
    }

    private static String sha256(byte[] data) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(data), 0, 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Grava o áudio num arquivo temporário: o campo de arquivo do WhatsApp Web recebe um
     * caminho, como quando uma pessoa escolhe o arquivo na janela "Abrir".
     */
    private static Path writeToDisk(AudioAttachment audio) {
        try {
            Path folder = Files.createTempDirectory("assistant-envio-");
            Path file = folder.resolve("resposta." + audio.fileExtension());
            Files.write(file, audio.data());
            return file;
        } catch (IOException e) {
            throw new MessagingException("Falha ao preparar o arquivo de áudio", e);
        }
    }

    /** Apaga o temporário e a pasta dele; sobra em disco não justifica derrubar o envio. */
    private static void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.getParent());
        } catch (IOException e) {
            log.debug("Não consegui apagar o arquivo temporário {}", file);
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
        // O gancho precisa estar ativo antes de a página criar o blob do áudio.
        try {
            page.installBlobHook();
        } catch (WebDriverException e) {
            log.debug("Não foi possível instalar o gancho de blobs: {}", firstLine(e.getMessage()));
        }
    }

    /** Arquivo onde ficam os IDs já respondidos, para não repetir nada entre execuções. */
    private Path seenIdsFile() {
        return sessionDir.resolve("seen-ids.txt");
    }

    /**
     * Relê o que já foi respondido em execuções anteriores.
     *
     * Só esperar o histórico carregar não basta: numa conversa grande ele pode demorar mais do
     * que o tempo limite, e as mensagens antigas acabariam respondidas de novo. Gravar os IDs
     * em disco fecha essa brecha de vez.
     */
    private void loadSeenIds() {
        Path file = seenIdsFile();
        if (!Files.exists(file)) {
            return;
        }
        try {
            List<String> ids = Files.readAllLines(file, StandardCharsets.UTF_8);
            ids.stream().map(String::strip).filter(id -> !id.isEmpty()).forEach(seenIds::add);
            log.debug("{} mensagens já respondidas em execuções anteriores", seenIds.size());
        } catch (IOException e) {
            log.warn("Não consegui ler {}: {}", file, e.getMessage());
        }
    }

    /** Grava os IDs já respondidos (os mais recentes) para a próxima execução. */
    private void saveSeenIds() {
        Path file = seenIdsFile();
        try {
            Files.createDirectories(sessionDir);
            Files.write(file, seenIds, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Não consegui gravar {}: {}", file, e.getMessage());
        }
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
        log.info("{} mensagens antigas ignoradas (só respondo o que chegar a partir de agora)",
                seenIds.size());
    }

    private List<String> readIdsSafely() {
        try {
            return page.readLastMessages(MESSAGES_PER_READ).stream().map(WebMessage::dataId).toList();
        } catch (WebDriverException e) {
            return List.of();
        }
    }

    /**
     * Uma leitura da conversa aberta. Fica travada com os envios: o navegador atende um
     * comando por vez, e o canal do Telegram envia pelo WhatsApp em outra thread.
     */
    private synchronized void readOnce(MessageListener listener) {
        boolean hasNew = false;
        List<WebMessage> messages = page.readLastMessages(MESSAGES_PER_READ);
        Set<String> currentIds = new HashSet<>();
        messages.forEach(m -> currentIds.add(m.dataId()));
        for (WebMessage message : messages) {
            if (seenIds.add(message.dataId())) {
                hasNew = true;
                if (message.voice() && isOwnAudioEcho(currentIds)) {
                    log.info("Ignorando o próprio áudio do bot: data-id={}", message.dataId());
                    continue;
                }
                log.info("Mensagem nova: data-id={} fromMe={} voz={} texto=\"{}\"",
                        message.dataId(), message.fromMe(), message.voice(), message.text());
                WebMessage toDeliver = message.voice()
                        ? attachAudio(message)
                        : message;
                deliver(toDeliver, openChatNumber, listener);
            }
        }
        if (hasNew) {
            saveSeenIds();
            dumpDomIfEnabled();
        }
    }

    private void pollMessages(MessageListener listener) {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                readOnce(listener);
                lastReadError = null;
            } catch (NoSuchSessionException e) {
                log.error("O navegador foi fechado. Encerrando o bot.");
                return;
            } catch (WebDriverException e) {
                // A página pode estar se atualizando; tenta de novo no próximo ciclo.
                // Só registra quando o erro muda, para não repetir a mesma linha a cada segundo.
                String error = firstLine(e.getMessage());
                if (!error.equals(lastReadError)) {
                    log.warn("Falha ao ler mensagens (tentando de novo): {}", error);
                    lastReadError = error;
                }
            }
            sleep(POLL_INTERVAL);
        }
    }

    /**
     * true se o balão de voz novo é, na verdade, um áudio que o bot acabou de mandar.
     *
     * O WhatsApp Web troca o {@code data-id} do balão quando o envio termina: o id anotado
     * no envio some da conversa e aparece outro, que pareceria uma mensagem de voz nova. Se
     * algum envio recente teve o id sumido (ou não teve id reconhecido), o balão novo é dele.
     */
    private boolean isOwnAudioEcho(Set<String> currentIds) {
        Instant now = Instant.now();
        ownAudios.removeIf(sent -> sent.sentAt().plus(OWN_AUDIO_WINDOW).isBefore(now));
        for (var it = ownAudios.iterator(); it.hasNext(); ) {
            OwnAudio sent = it.next();
            if (sent.ids().stream().noneMatch(currentIds::contains)) {
                it.remove();
                return true;
            }
        }
        return false;
    }

    /**
     * Converte o áudio para WAV 16 kHz mono usando a Web Audio API do navegador já aberto.
     * O WhatsApp manda OGG/Opus, que o Java não decodifica sozinho.
     */
    @Override
    public synchronized AudioAttachment toWav16kMono(AudioAttachment source) {
        if (page == null) {
            throw new AudioConversionException("WhatsApp Web ainda não foi aberto");
        }
        AudioAttachment wav = page.convertToWav(source, AUDIO_CONVERT_TIMEOUT);
        log.debug("Áudio convertido: {} bytes ({}) -> {} bytes (WAV 16 kHz mono)",
                source.data().length, source.mimeType(), wav.data().length);
        return wav;
    }

    /**
     * Já entrega o áudio em WAV: a conversão usa o navegador, e assim a transcrição pode rodar
     * em paralelo com o envio da mensagem de espera sem disputar o navegador.
     */
    private AudioAttachment asWav(AudioAttachment audio) {
        try {
            return toWav16kMono(audio);
        } catch (AudioConversionException | WebDriverException e) {
            log.debug("Conversão antecipada falhou; a transcrição tenta de novo: {}", e.getMessage());
            return audio;
        }
    }

    /** Tenta baixar o áudio do balão; em caso de falha, registra o motivo e devolve a mensagem sem anexo. */
    private WebMessage attachAudio(WebMessage message) {
        try {
            WhatsAppWebPage.AudioDownload download = page.downloadAudio(message.dataId(), AUDIO_DOWNLOAD_TIMEOUT);
            if (download.succeeded()) {
                log.info("Áudio baixado: data-id={} {} bytes ({})",
                        message.dataId(), download.audio().data().length, download.audio().mimeType());
                return message.withAudio(asWav(download.audio()));
            }
            log.warn("Não consegui baixar o áudio {}: {}", message.dataId(), download.error());
            return message;
        } catch (WebDriverException e) {
            log.warn("Falha ao baixar o áudio {}: {}", message.dataId(), firstLine(e.getMessage()));
            return message;
        }
    }

    private static void deliver(WebMessage message, String chatNumber, MessageListener listener) {
        try {
            listener.onMessage(message.toIncomingMessage(chatNumber));
        } catch (RuntimeException e) {
            log.error("Erro ao processar mensagem {}", message.dataId(), e);
        }
    }

    /** No modo diagnóstico, grava o HTML dos últimos 3 balões e do rodapé em session/dom-dump.html. */
    private void dumpDomIfEnabled() {
        if (!domDumpEnabled) {
            return;
        }
        Path file = sessionDir.resolve("dom-dump.html");
        try {
            Files.createDirectories(sessionDir);
            Files.writeString(file, page.dumpConversationHtml(3), StandardCharsets.UTF_8);
            log.info("Diagnóstico: HTML da conversa gravado em {}", file.toAbsolutePath());
        } catch (IOException | WebDriverException e) {
            log.warn("Diagnóstico: não foi possível gravar {}: {}", file, firstLine(e.getMessage()));
        }
    }

    /** Primeira linha da mensagem de erro (as do Selenium são muito longas). */
    private static String firstLine(String message) {
        if (message == null) {
            return "(sem detalhes)";
        }
        int end = message.indexOf('\n');
        return end >= 0 ? message.substring(0, end) : message;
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
