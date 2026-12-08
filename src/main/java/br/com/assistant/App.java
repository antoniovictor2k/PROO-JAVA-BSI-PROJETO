package br.com.assistant;

import br.com.assistant.bot.Bot;
import br.com.assistant.bot.command.CommandRegistry;
import br.com.assistant.bot.command.EchoCommand;
import br.com.assistant.bot.command.HelpCommand;
import br.com.assistant.bot.command.PingCommand;
import br.com.assistant.bot.handler.CommandHandler;
import br.com.assistant.bot.handler.CompanyBridgeHandler;
import br.com.assistant.bot.handler.ConversationHandler;
import br.com.assistant.bot.handler.MessageHandler;
import br.com.assistant.bot.policy.AllowedChatsPolicy;
import br.com.assistant.bot.policy.OwnerOnlyPolicy;
import br.com.assistant.company.CompanyAgent;
import br.com.assistant.company.CompanyBridge;
import br.com.assistant.company.NvidiaAgentBrain;
import br.com.assistant.conversation.CompanyService;
import br.com.assistant.config.AppConfig;
import br.com.assistant.config.AppConfig.AiSettings;
import br.com.assistant.config.AppConfig.TranscriptionSettings;
import br.com.assistant.config.AppConfig.VoiceSettings;
import br.com.assistant.config.PhoneNumbers;
import br.com.assistant.conversation.Assistant;
import br.com.assistant.conversation.FallbackIntentRecognizer;
import br.com.assistant.conversation.IntentRecognizer;
import br.com.assistant.conversation.KeywordIntentRecognizer;
import br.com.assistant.conversation.NvidiaIntentRecognizer;
import br.com.assistant.conversation.Moment;
import br.com.assistant.conversation.PhraseBook;
import br.com.assistant.conversation.SimulatedCompanyService;
import br.com.assistant.messaging.AudioConverter;
import br.com.assistant.messaging.MessageListener;
import br.com.assistant.messaging.selenium.SeleniumWhatsAppClient;
import br.com.assistant.messaging.telegram.TelegramClient;
import br.com.assistant.speech.AzureTextToSpeech;
import br.com.assistant.speech.CachingTextToSpeech;
import br.com.assistant.speech.FallbackTextToSpeech;
import br.com.assistant.speech.ShortenedTextToSpeech;
import br.com.assistant.speech.SystemTextToSpeech;
import br.com.assistant.speech.TextToSpeech;
import br.com.assistant.transcription.FallbackSpeechToText;
import br.com.assistant.transcription.NormalizingSpeechToText;
import br.com.assistant.transcription.NvidiaSpeechToText;
import br.com.assistant.transcription.RetryingSpeechToText;
import br.com.assistant.transcription.SpeechToText;
import br.com.assistant.transcription.VoskModelDownloader;
import br.com.assistant.transcription.VoskSpeechToText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Ponto de entrada: monta as dependências e conecta ao WhatsApp. */
public final class App {

    private static final Logger log = LoggerFactory.getLogger(App.class);

    private App() {
    }

    public static void main(String[] args) {
        AppConfig config = AppConfig.load(Path.of("config.properties"));

        // Com a ponte ligada, o WhatsApp fica de olho na conversa com a empresa, não na sua.
        String watched = config.telegram().bridgeEnabled()
                ? config.telegram().equatorialWhatsapp()
                : config.bot().selfNumber();
        SeleniumWhatsAppClient whatsapp = new SeleniumWhatsAppClient(
                config.browser(), config.sessionDir(), watched, config.headless());
        whatsapp.enableDomDump(config.debugDom());

        CommandRegistry commands = new CommandRegistry();
        commands.register(new PingCommand())
                .register(new EchoCommand())
                .register(new HelpCommand(commands, config.bot().commandPrefix()));

        // O próprio número sempre é autorizado (com e sem o nono dígito)
        Set<String> allowed = new HashSet<>();
        config.bot().allowedNumbers().forEach(n -> allowed.addAll(PhoneNumbers.withNinthDigitVariants(n)));
        allowed.addAll(PhoneNumbers.withNinthDigitVariants(config.bot().selfNumber()));

        TelegramClient telegram = config.telegram().enabled()
                ? new TelegramClient(config.telegram().token(), null, whatsapp)
                : null;
        CompanyBridge bridge = config.telegram().bridgeEnabled()
                ? new CompanyBridge("Equatorial", config.telegram().equatorialWhatsapp(), whatsapp, telegram,
                        config.sessionDir().resolve("conversa-equatorial.txt"))
                : null;

        SpeechToText speechToText = buildSpeechToText(config.transcription(), whatsapp);
        List<MessageHandler> handlers = new ArrayList<>();
        if (bridge != null) {
            handlers.add(new CompanyBridgeHandler(bridge, config.bot().commandPrefix()));
        }
        handlers.add(new CommandHandler(commands, config.bot().commandPrefix()));
        Assistant assistant = buildAssistant(config.ai(), bridge, config.sessionDir());
        TextToSpeech voice = buildTextToSpeech(config.voice(), config.sessionDir());
        if (telegram != null) {
            // Avisos de andamento ("tô falando com a Equatorial"): o texto sai na hora e o áudio logo depois.
            assistant.onProgress((chat, text) -> {
                telegram.sendText(chat, "⏳ _" + text + "_");
                if (voice != null) {
                    Thread.startVirtualThread(() -> {
                        try {
                            telegram.sendAudio(chat, voice.synthesize(br.com.assistant.bot.Bot.spoken(text)));
                        } catch (RuntimeException e) {
                            log.warn("Não consegui mandar o áudio do aviso: {}", e.getMessage());
                        }
                    });
                }
            });
        }
        handlers.add(new ConversationHandler(assistant, speechToText,
                config.bot().commandPrefix(), config.bot().replyPrefix()));

        prepareFixedAudios(voice, whatsapp);
        if (telegram != null) {
            runOnTelegram(config, whatsapp, telegram, bridge, handlers, voice);
            return;
        }

        Bot bot = new Bot(whatsapp, handlers, new OwnerOnlyPolicy(allowed), config.bot(), voice);
        announceWaits(bot, config);

        // Abre o WhatsApp Web e fica lendo mensagens até o programa ser encerrado
        whatsapp.run(bot);
    }

    /**
     * Clientes no Telegram, WhatsApp em segundo plano.
     *
     * O WhatsApp Web continua aberto, sem responder clientes: ele converte os áudios
     * (OGG/Opus) e, com a ponte ligada, conversa com a Equatorial. O Telegram só começa quando
     * o WhatsApp está pronto, para a primeira conversão não falhar.
     */
    private static void runOnTelegram(AppConfig config, SeleniumWhatsAppClient whatsapp, TelegramClient telegram,
                                      CompanyBridge bridge, List<MessageHandler> handlers, TextToSpeech voice) {
        Bot bot = new Bot(telegram, handlers, new AllowedChatsPolicy(config.telegram().allowedChats()),
                config.bot(), voice);
        announceWaits(bot, config);
        if (config.telegram().allowedChats().isEmpty()) {
            log.warn("telegram.allowed-chats vazio: qualquer pessoa que achar o bot pode usá-lo.");
        }

        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        whatsapp.whenReady(ready::countDown);
        MessageListener companyListener = bridge != null ? bridge : message -> { };
        Thread background = new Thread(() -> whatsapp.run(companyListener), "whatsapp");
        background.start();
        log.info(bridge != null
                ? "Abrindo o WhatsApp Web na conversa com a Equatorial (ponte: /equatorial no Telegram)..."
                : "Abrindo o WhatsApp Web (ele converte os áudios)...");
        try {
            ready.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        telegram.run(bot);
    }

    private static void announceWaits(Bot bot, AppConfig config) {
        if (config.bot().waitNotice()) {
            PhraseBook waits = new PhraseBook();
            bot.announceWaitWith(() -> waits.say(Moment.RECEIVED, java.util.Map.of()));
        }
    }

    /**
     * Monta o pipeline de transcrição conforme as chaves configuradas.
     * - NVIDIA é o principal, quando a chave está preenchida.
     * - Vosk entra como reserva: roda na própria máquina, sem internet.
     * - Sem nenhum dos dois, devolve {@code null} e o handler responde com o aviso.
     */
    /** Tentativas por provedor quando a falha é temporária (429 / 503 / timeout). */
    private static final int TRANSCRIPTION_ATTEMPTS = 4;

    /** Espera antes da segunda tentativa; dobra a cada rodada (1,5s, 3s, 6s). */
    private static final java.time.Duration TRANSCRIPTION_RETRY_DELAY = java.time.Duration.ofMillis(1_500);

    /** Envolve o provedor para que erros temporários do servidor não derrubem a transcrição. */
    private static SpeechToText withRetry(SpeechToText provider) {
        return new RetryingSpeechToText(provider, TRANSCRIPTION_ATTEMPTS, TRANSCRIPTION_RETRY_DELAY);
    }

    /**
     * Monta o Tonhão: a IA da NVIDIA interpreta as mensagens, com as palavras-chave de
     * reserva; as empresas, por enquanto, são simuladas.
     */
    static Assistant buildAssistant(AiSettings ai, CompanyBridge bridge) {
        return buildAssistant(ai, bridge, java.nio.file.Path.of("session"));
    }

    static Assistant buildAssistant(AiSettings ai, CompanyBridge bridge, java.nio.file.Path sessionDir) {
        return new Assistant(buildIntentRecognizer(ai), buildCompanies(ai, bridge, sessionDir), new PhraseBook());
    }

    /**
     * A Equatorial de verdade, quando há ponte com ela no WhatsApp e IA para conduzir a
     * conversa; as outras empresas (e a Equatorial, sem isso) continuam simuladas.
     */
    private static CompanyService buildCompanies(AiSettings ai, CompanyBridge bridge, java.nio.file.Path sessionDir) {
        CompanyService simulated = new SimulatedCompanyService();
        if (bridge == null || !ai.active()) {
            log.info("Empresas: simuladas (dados fictícios).");
            return simulated;
        }
        CompanyAgent equatorial = new CompanyAgent(bridge.company(), bridge,
                new NvidiaAgentBrain(ai.apiKey(), ai.endpoint(), ai.model(), ai.timeout()),
                sessionDir.resolve("aprendizado-" + bridge.company().toLowerCase() + ".txt"));
        log.info("Empresas: {} de verdade pelo WhatsApp; as outras simuladas.", bridge.company());
        return (company, service, data) -> bridge.company().equalsIgnoreCase(company)
                ? equatorial.fetch(company, service, data)
                : simulated.fetch(company, service, data);
    }

    private static IntentRecognizer buildIntentRecognizer(AiSettings ai) {
        IntentRecognizer keywords = new KeywordIntentRecognizer();
        if (!ai.active()) {
            log.info("Interpretação das mensagens: só palavras-chave (sem IA).");
            return keywords;
        }
        log.info("Interpretação das mensagens: IA da NVIDIA ({}) + palavras-chave.", ai.model());
        return new FallbackIntentRecognizer(List.of(
                new NvidiaIntentRecognizer(ai.apiKey(), ai.endpoint(), ai.model(), ai.timeout()),
                keywords));
    }

    /**
     * Monta a voz da resposta falada, ou devolve null quando o bot deve responder só por
     * escrito.
     *
     * Ordem: o Azure primeiro, com a voz do Antonio, a mais natural; e a voz do sistema
     * operacional como reserva, que funciona sem internet e sem chave. A NVIDIA fica só na
     * transcrição.
     */
    /**
     * Deixa prontos os áudios das falas fixas do roteiro (boas-vindas, despedida...).
     *
     * A voz é gerada em segundo plano enquanto o WhatsApp Web carrega; quando a página abre,
     * os áudios são convertidos para o formato do WhatsApp. Tudo fica guardado em disco, então
     * das próximas vezes não há nada a fazer.
     */
    private static void prepareFixedAudios(TextToSpeech voice, SeleniumWhatsAppClient whatsapp) {
        if (!(voice instanceof ShortenedTextToSpeech shortened)
                || !(shortened.delegate() instanceof CachingTextToSpeech cache)) {
            return;
        }
        List<String> phrases = PhraseBook.fixedPhrases();
        java.util.concurrent.CompletableFuture<List<br.com.assistant.messaging.AudioAttachment>> audios =
                java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    List<br.com.assistant.messaging.AudioAttachment> ready = new ArrayList<>();
                    for (String phrase : phrases) {
                        try {
                            ready.add(cache.synthesize(phrase));
                        } catch (RuntimeException e) {
                            log.debug("Não consegui preparar \"{}\": {}", phrase, e.getMessage());
                        }
                    }
                    return ready;
                });
        whatsapp.whenReady(() -> {
            long started = System.nanoTime();
            int ready = whatsapp.prepareAudios(audios.join());
            log.info("{} áudios de falas fixas prontos ({} ms)", ready, (System.nanoTime() - started) / 1_000_000);
        });
    }

    static TextToSpeech buildTextToSpeech(VoiceSettings v) {
        return buildTextToSpeech(v, null);
    }

    private static TextToSpeech buildTextToSpeech(VoiceSettings v, Path sessionDir) {
        if (!v.enabled()) {
            log.info("Resposta falada desligada (voice.enabled=false).");
            return null;
        }

        List<TextToSpeech> voices = new ArrayList<>();
        if (v.azureEnabled()) {
            voices.add(new AzureTextToSpeech(v.azureKey(), v.azureRegion(), v.azureVoice()));
        }
        if (SystemTextToSpeech.isSupported()) {
            voices.add(new SystemTextToSpeech(v.systemVoice()));
        }
        if (voices.isEmpty()) {
            log.warn("Resposta falada indisponível: sem chave do Azure e sem voz de sistema.");
            return null;
        }

        String names = voices.stream().map(TextToSpeech::name).reduce((a, b) -> a + " + " + b).orElse("");
        log.info("Resposta falada ativa: {}", names);
        TextToSpeech chosen = voices.size() == 1 ? voices.get(0) : new FallbackTextToSpeech(voices);
        // Áudios já gerados ficam guardados: a mesma fala não é gerada duas vezes.
        TextToSpeech cached = new CachingTextToSpeech(chosen,
                sessionDir == null ? null : sessionDir.resolve("voice-cache"));
        return new ShortenedTextToSpeech(cached, v.maxChars());
    }

    private static SpeechToText buildSpeechToText(TranscriptionSettings t, AudioConverter converter) {
        List<SpeechToText> providers = new ArrayList<>();
        if (t.nvidiaEnabled()) {
            providers.add(withRetry(new NvidiaSpeechToText(
                    t.nvidiaApiKey(), t.nvidiaEndpoint(), t.nvidiaLanguage(), converter)));
        }
        // Reserva final: roda na própria máquina, sem internet e sem chave.
        if (t.voskEnabled() && VoskModelDownloader.ensureModel(t.voskModelDir(), t.voskModelUrl())) {
            providers.add(new VoskSpeechToText(t.voskModelDir(), converter));
        }
        if (providers.isEmpty()) {
            log.warn("Transcrição desativada: sem chave de API e sem o modelo local do Vosk.");
            return null;
        }
        String names = providers.stream().map(SpeechToText::name).reduce((a, b) -> a + " + " + b).orElse("");
        log.info("Transcrição ativa: {}", names);
        SpeechToText chosen = providers.size() == 1
                ? providers.get(0)
                : new FallbackSpeechToText(providers, t.cooldown());
        // Cada provedor escreve número de um jeito; aqui todos saem no mesmo formato.
        return new NormalizingSpeechToText(chosen);
    }
}
