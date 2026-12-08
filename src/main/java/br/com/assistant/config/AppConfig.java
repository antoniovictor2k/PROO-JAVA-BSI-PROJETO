package br.com.assistant.config;

import br.com.assistant.conversation.NvidiaIntentRecognizer;
import br.com.assistant.speech.AzureTextToSpeech;
import br.com.assistant.transcription.NvidiaSpeechToText;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Configuração da aplicação, carregada do arquivo config.properties.
 *
 * @param sessionDir    pasta onde a sessão do WhatsApp (perfil do navegador) fica salva
 * @param browser       navegador controlado pelo Selenium
 * @param bot           regras de funcionamento do bot
 * @param headless      true para rodar o navegador sem janela (só pelo terminal)
 * @param debugDom      true para gravar o HTML da conversa em session/dom-dump.html (diagnóstico)
 * @param transcription chaves e opções dos provedores de transcrição (NVIDIA e Vosk)
 * @param voice         resposta falada
 * @param ai            IA que entende o que o cliente quis dizer
 * @param telegram      canal do Telegram com os clientes
 */
public record AppConfig(Path sessionDir, Browser browser, BotSettings bot,
                        boolean headless, boolean debugDom, TranscriptionSettings transcription,
                        VoiceSettings voice, AiSettings ai, TelegramSettings telegram) {

    /**
     * Canal do Telegram.
     *
     * @param enabled      true quando os clientes falam com o bot pelo Telegram (bot.channel=telegram)
     * @param token        token do bot, dado pelo @BotFather
     * @param allowedChats conversas autorizadas (chat id); vazio libera todo mundo
     * @param equatorialWhatsapp WhatsApp da Equatorial para a ponte; vazio desliga a ponte
     */
    public record TelegramSettings(boolean enabled, String token, Set<String> allowedChats,
                                   String equatorialWhatsapp) {

        /** true quando há ponte com a Equatorial pelo WhatsApp. */
        public boolean bridgeEnabled() {
            return enabled && equatorialWhatsapp != null && !equatorialWhatsapp.isBlank();
        }
    }

    /**
     * IA que interpreta as mensagens do cliente.
     *
     * @param enabled  se a IA é usada; desligada, só as palavras-chave
     * @param apiKey   chave da NVIDIA (a mesma da transcrição)
     * @param endpoint endereço do serviço de texto da NVIDIA
     * @param model    modelo de linguagem
     * @param timeout  tempo máximo de espera pela resposta
     */
    public record AiSettings(boolean enabled, String apiKey, String endpoint, String model, Duration timeout) {

        /** Ligada e com chave. */
        public boolean active() {
            return enabled && apiKey != null && !apiKey.isBlank();
        }
    }

    /**
     * Configuração da resposta falada.
     *
     * @param enabled        se o bot repete a resposta em áudio
     * @param azureKey       chave do Azure AI Speech; vazia deixa o Azure de fora
     * @param azureRegion    região do recurso no Azure (ex.: brazilsouth)
     * @param azureVoice     voz neural do Azure (ex.: pt-BR-AntonioNeural)
     * @param systemVoice    voz do sistema operacional; vazio usa a masculina brasileira padrão
     * @param maxChars       tamanho máximo do texto falado, para não gerar áudio quilométrico
     */
    public record VoiceSettings(boolean enabled, String azureKey, String azureRegion, String azureVoice,
                                String systemVoice, int maxChars) {

        public boolean azureEnabled() {
            return azureKey != null && !azureKey.isBlank();
        }
    }

    /**
     * Regras de funcionamento do bot.
     *
     * @param signature  assinatura em itálico no fim das respostas; vazia não assina
     * @param waitNotice avisa "aguarde, estou analisando" ao receber um áudio
     */
    public record BotSettings(String commandPrefix, String replyPrefix,
                              String selfNumber, Set<String> allowedNumbers, String signature,
                              boolean waitNotice) {

        /** Sem assinatura e sem aviso de espera. */
        public BotSettings(String commandPrefix, String replyPrefix, String selfNumber,
                           Set<String> allowedNumbers) {
            this(commandPrefix, replyPrefix, selfNumber, allowedNumbers, "", false);
        }

        /** Sem aviso de espera. */
        public BotSettings(String commandPrefix, String replyPrefix, String selfNumber,
                           Set<String> allowedNumbers, String signature) {
            this(commandPrefix, replyPrefix, selfNumber, allowedNumbers, signature, false);
        }
    }

    /**
     * Configuração da transcrição de áudio.
     *
     * @param nvidiaApiKey   chave da NVIDIA (principal). Vazia = desativado.
     * @param nvidiaEndpoint endereço do serviço de voz da NVIDIA
     * @param nvidiaLanguage código do idioma enviado à NVIDIA (ex.: pt-BR)
     * @param cooldown     tempo que um provedor fica pausado depois de uma falha temporária
     * @param voskEnabled  true para transcrever na própria máquina, sem internet
     * @param voskModelDir pasta onde fica o modelo de voz do Vosk
     * @param voskModelUrl endereço do modelo, baixado automaticamente na primeira execução
     */
    public record TranscriptionSettings(String nvidiaApiKey, String nvidiaEndpoint,
                                        String nvidiaLanguage, Duration cooldown,
                                        boolean voskEnabled, Path voskModelDir, String voskModelUrl) {
        public boolean nvidiaEnabled() {
            return nvidiaApiKey != null && !nvidiaApiKey.isBlank();
        }

        public boolean anyEnabled() {
            return nvidiaEnabled() || voskEnabled;
        }
    }

    /**
     * Modelo grande de português do Vosk (~1,7 GB), baixado na primeira execução.
     *
     * É o que entende melhor fala solta. Em máquina apertada de disco ou memória, troque
     * por {@link #SMALL_VOSK_MODEL_URL} na propriedade {@code vosk.model-url}.
     */
    public static final String DEFAULT_VOSK_MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-pt-fb-v0.1.1-20220516_2113.zip";

    /** Modelo pequeno (~31 MB): cabe em qualquer lugar, mas erra bem mais palavras. */
    public static final String SMALL_VOSK_MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip";

    /** Lê o arquivo informado (em UTF-8) e monta a configuração. */
    public static AppConfig load(Path file) {
        if (!Files.exists(file)) {
            throw new ConfigException("Arquivo de configuração não encontrado: " + file.toAbsolutePath()
                    + ". Copie o config.example.properties para config.properties.");
        }
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IOException e) {
            throw new ConfigException("Não foi possível ler " + file, e);
        }
        return fromProperties(props);
    }

    /** Monta a configuração a partir de um Properties (útil também nos testes). */
    public static AppConfig fromProperties(Properties props) {
        Path sessionDir = Path.of(props.getProperty("whatsapp.session-dir", "session").trim());
        Browser browser = Browser.from(props.getProperty("whatsapp.browser", "chrome"));

        BotSettings bot = new BotSettings(
                props.getProperty("bot.command-prefix", "/").trim(),
                props.getProperty("bot.reply-prefix", "").trim(),
                PhoneNumbers.digitsOnly(required(props, "bot.self-number")),
                parseNumbers(props.getProperty("bot.allowed-numbers", "")),
                props.getProperty("bot.signature", "Assistente Tonhão").trim(),
                Boolean.parseBoolean(props.getProperty("bot.wait-notice", "true").trim()));

        boolean headless = Boolean.parseBoolean(props.getProperty("whatsapp.headless", "false").trim());
        boolean debugDom = Boolean.parseBoolean(props.getProperty("bot.debug-dom", "false").trim());

        TranscriptionSettings transcription = new TranscriptionSettings(
                props.getProperty("nvidia.api-key", "").trim(),
                props.getProperty("nvidia.endpoint", NvidiaSpeechToText.DEFAULT_ENDPOINT).trim(),
                props.getProperty("nvidia.language", NvidiaSpeechToText.DEFAULT_LANGUAGE).trim(),
                Duration.ofSeconds(parseLong(props.getProperty("transcription.cooldown-seconds", "60"))),
                Boolean.parseBoolean(props.getProperty("vosk.enabled", "true").trim()),
                Path.of(props.getProperty("vosk.model-dir", "models/vosk-pt").trim()),
                props.getProperty("vosk.model-url", DEFAULT_VOSK_MODEL_URL).trim());

        VoiceSettings voice = new VoiceSettings(
                Boolean.parseBoolean(props.getProperty("voice.enabled", "true").trim()),
                props.getProperty("azure.speech-key", "").trim(),
                props.getProperty("azure.speech-region", AzureTextToSpeech.DEFAULT_REGION).trim(),
                props.getProperty("voice.azure-voice", AzureTextToSpeech.DEFAULT_VOICE).trim(),
                props.getProperty("voice.system-name", "").trim(),
                (int) parseLong(props.getProperty("voice.max-chars", "600")));

        AiSettings ai = new AiSettings(
                Boolean.parseBoolean(props.getProperty("ai.enabled", "true").trim()),
                transcription.nvidiaApiKey(),
                props.getProperty("ai.endpoint", NvidiaIntentRecognizer.DEFAULT_ENDPOINT).trim(),
                props.getProperty("ai.model", NvidiaIntentRecognizer.DEFAULT_MODEL).trim(),
                Duration.ofSeconds(parseLong(props.getProperty("ai.timeout-seconds",
                        String.valueOf(NvidiaIntentRecognizer.DEFAULT_TIMEOUT.toSeconds())))));

        String channel = props.getProperty("bot.channel", "whatsapp").trim().toLowerCase(java.util.Locale.ROOT);
        if (!channel.equals("whatsapp") && !channel.equals("telegram")) {
            throw new ConfigException("bot.channel deve ser whatsapp ou telegram, não \"" + channel + "\"");
        }
        TelegramSettings telegram = new TelegramSettings(
                channel.equals("telegram"),
                props.getProperty("telegram.bot-token", "").trim(),
                Arrays.stream(props.getProperty("telegram.allowed-chats", "").split(","))
                        .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet()),
                PhoneNumbers.digitsOnly(props.getProperty("equatorial.whatsapp", "")));
        if (telegram.enabled() && telegram.token().isEmpty()) {
            throw new ConfigException("bot.channel=telegram precisa do telegram.bot-token (crie o bot no @BotFather)");
        }

        return new AppConfig(sessionDir, browser, bot, headless, debugDom, transcription, voice, ai, telegram);
    }

    private static String required(Properties props, String key) {
        String value = props.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new ConfigException("Configuração obrigatória ausente: " + key);
        }
        return value.trim();
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new ConfigException("Valor numérico inválido: " + value);
        }
    }

    private static Set<String> parseNumbers(String csv) {
        return Arrays.stream(csv.split(","))
                .map(PhoneNumbers::digitsOnly)
                .filter(number -> !number.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }
}
