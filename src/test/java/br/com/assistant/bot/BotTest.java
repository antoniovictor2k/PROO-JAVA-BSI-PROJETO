package br.com.assistant.bot;

import br.com.assistant.bot.command.CommandRegistry;
import br.com.assistant.bot.command.EchoCommand;
import br.com.assistant.bot.command.HelpCommand;
import br.com.assistant.bot.command.PingCommand;
import br.com.assistant.bot.handler.AudioTranscriptionHandler;
import br.com.assistant.bot.handler.CommandHandler;
import br.com.assistant.bot.handler.ConversationHandler;
import br.com.assistant.bot.handler.MessageHandler;
import br.com.assistant.bot.policy.OwnerOnlyPolicy;
import br.com.assistant.config.AppConfig.BotSettings;
import br.com.assistant.conversation.Assistant;
import br.com.assistant.conversation.KeywordIntentRecognizer;
import br.com.assistant.conversation.PhraseBook;
import br.com.assistant.conversation.SimulatedCompanyService;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessagingGateway;
import br.com.assistant.speech.SpeechSynthesisException;
import br.com.assistant.speech.TextToSpeech;
import br.com.assistant.transcription.SpeechToText;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BotTest {

    private static final String SELF = "5598999999999";
    private static final String FRIEND = "5598911112222";
    private static final String STRANGER = "5511933334444";

    /** Gateway falso: guarda o que seria enviado em vez de enviar. */
    private static class FakeGateway implements MessagingGateway {
        final List<String[]> sent = new ArrayList<>();
        final List<AudioAttachment> audios = new ArrayList<>();

        @Override
        public void sendText(String toNumber, String text) {
            sent.add(new String[] {toNumber, text});
        }

        @Override
        public void sendAudio(String toNumber, AudioAttachment audio) {
            audios.add(audio);
        }
    }

    /** Voz falsa: guarda o que falou e, se pedido, falha sempre. */
    private record FakeVoice(boolean fails, List<String> spoken) implements TextToSpeech {

        @Override
        public String name() {
            return "falsa";
        }

        @Override
        public AudioAttachment synthesize(String text) {
            spoken.add(text);
            if (fails) {
                throw new SpeechSynthesisException("voz fora do ar");
            }
            return new AudioAttachment(text.getBytes(StandardCharsets.UTF_8), "audio/wav");
        }
    }

    /** SpeechToText falso: devolve sempre o mesmo texto. */
    private static class FakeSpeechToText implements SpeechToText {
        @Override
        public String name() {
            return "fake";
        }

        @Override
        public String transcribe(AudioAttachment audio) {
            return "quero minha segunda via da Equatorial";
        }
    }

    private FakeGateway gateway;
    private Bot bot;
    private BotSettings settings;
    private List<MessageHandler> handlers;

    @BeforeEach
    void setUp() {
        gateway = new FakeGateway();
        settings = new BotSettings("/", "🤖", SELF, Set.of(FRIEND));
        CommandRegistry commands = new CommandRegistry();
        commands.register(new PingCommand())
                .register(new EchoCommand())
                .register(new HelpCommand(commands, "/"));
        handlers = List.of(
                new CommandHandler(commands, "/"),
                new AudioTranscriptionHandler(new FakeSpeechToText()));
        bot = new Bot(gateway, handlers, new OwnerOnlyPolicy(settings.allowedNumbers()), settings);
    }

    /** Mesmo bot do setUp, mas com voz: usado nos testes da resposta falada. */
    private Bot talkingBot(TextToSpeech voice) {
        return new Bot(gateway, handlers, new OwnerOnlyPolicy(settings.allowedNumbers()),
                settings, voice);
    }

    private static IncomingMessage text(String id, String number, String body, boolean fromMe) {
        return new IncomingMessage(id, number + "@s.whatsapp.net", number, "", body, fromMe, Instant.now());
    }

    private static IncomingMessage voice(String id, String number, boolean fromMe, AudioAttachment audio) {
        return new IncomingMessage(id, number + "@s.whatsapp.net", number, "", "", fromMe,
                Instant.now(), true, audio);
    }

    @Test
    void answersOwnCommandOnSelfNumber() {
        bot.onMessage(text("1", SELF, "/ping", true));

        assertEquals(1, gateway.sent.size());
        assertEquals(SELF, gateway.sent.get(0)[0]);
        assertTrue(gateway.sent.get(0)[1].startsWith("🤖 pong"));
    }

    @Test
    void answersAllowedContact() {
        bot.onMessage(text("2", FRIEND, "/eco teste", false));

        assertEquals(FRIEND, gateway.sent.get(0)[0]);
        assertEquals("🤖 teste", gateway.sent.get(0)[1]);
    }

    @Test
    void ignoresStranger() {
        bot.onMessage(text("3", STRANGER, "/ping", false));

        assertTrue(gateway.sent.isEmpty());
    }

    @Test
    void ignoresPlainTextAndOwnReplies() {
        bot.onMessage(text("4", SELF, "bom dia", true));
        bot.onMessage(text("5", SELF, "🤖 pong 🏓 Estou online!", true));

        assertTrue(gateway.sent.isEmpty());
    }

    @Test
    void ignoresDuplicatedEvent() {
        bot.onMessage(text("6", SELF, "/ping", true));
        bot.onMessage(text("6", SELF, "/ping", true));

        assertEquals(1, gateway.sent.size());
    }

    @Test
    void explainsUnknownCommand() {
        bot.onMessage(text("7", SELF, "/xyz", true));

        assertTrue(gateway.sent.get(0)[1].contains("/ajuda"));
    }

    @Test
    void transcribesVoiceMessage() {
        AudioAttachment audio = new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg");

        bot.onMessage(voice("8", SELF, true, audio));

        assertEquals(1, gateway.sent.size());
        assertEquals("🤖 Você disse: quero minha segunda via da Equatorial", gateway.sent.get(0)[1]);
    }

    @Test
    void answersWhenAudioDownloadFailed() {
        bot.onMessage(voice("9", SELF, true, null));

        assertEquals(1, gateway.sent.size());
        assertTrue(gateway.sent.get(0)[1].contains("Não consegui ler esse áudio"));
    }

    @Test
    void alsoAnswersWithAudioWhenThereIsAVoice() {
        List<String> spoken = new ArrayList<>();

        talkingBot(new FakeVoice(false, spoken)).onMessage(text("10", SELF, "/eco bom dia", true));

        assertEquals(1, gateway.sent.size(), "a resposta escrita continua indo");
        assertEquals(1, gateway.audios.size(), "e o áudio vai junto");
        // O áudio fala a resposta sem o prefixo decorativo, que é marca visual.
        assertEquals("bom dia", spoken.get(0));
        assertEquals("🤖 bom dia", gateway.sent.get(0)[1]);
    }

    @Test
    void speaksTheTranscriptionBack() {
        List<String> spoken = new ArrayList<>();
        AudioAttachment audio = new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg");

        talkingBot(new FakeVoice(false, spoken)).onMessage(voice("11", SELF, true, audio));

        assertEquals("Você disse: quero minha segunda via da Equatorial", spoken.get(0));
        assertEquals(1, gateway.audios.size());
    }

    @Test
    void doesNotAnswerWithAudioWhenThereIsNoVoice() {
        bot.onMessage(text("12", SELF, "/ping", true));

        assertEquals(1, gateway.sent.size());
        assertTrue(gateway.audios.isEmpty());
    }

    @Test
    void stillAnswersInWritingWhenTheVoiceFails() {
        talkingBot(new FakeVoice(true, new ArrayList<>()))
                .onMessage(text("13", SELF, "/ping", true));

        assertEquals(1, gateway.sent.size(), "falha na voz não pode derrubar a resposta escrita");
        assertTrue(gateway.audios.isEmpty());
    }

    /** Bot com o Tonhão no lugar da simples repetição do áudio. */
    private Bot conversingBot(String replyPrefix) {
        BotSettings conversing = new BotSettings("/", replyPrefix, SELF, Set.of(FRIEND));
        CommandRegistry commands = new CommandRegistry();
        commands.register(new PingCommand());
        Assistant tonhao = new Assistant(new KeywordIntentRecognizer(), new SimulatedCompanyService(),
                new PhraseBook(new Random(5)));
        return new Bot(gateway, List.of(
                new CommandHandler(commands, "/"),
                new ConversationHandler(tonhao, new FakeSpeechToText(), "/", replyPrefix)),
                new OwnerOnlyPolicy(conversing.allowedNumbers()), conversing);
    }

    @Test
    void answersPlainTextFollowingTheScript() {
        conversingBot("🤖").onMessage(text("20", FRIEND, "oi", false));

        assertEquals(1, gateway.sent.size());
        assertTrue(gateway.sent.get(0)[1].contains("Tonhão"), gateway.sent.get(0)[1]);
    }

    @Test
    void answersTheVoiceMessageInsteadOfRepeatingIt() {
        AudioAttachment audio = new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg");
        conversingBot("🤖").onMessage(voice("21", FRIEND, false, audio));

        String answer = gateway.sent.get(0)[1];
        assertTrue(answer.contains("Equatorial"), answer);
        assertTrue(!answer.contains("Você disse"), answer);
    }

    /** Sem prefixo nas respostas, só a lembrança do que foi enviado evita o laço. */
    @Test
    void doesNotAnswerItsOwnReplyReadBack() {
        Bot conversing = conversingBot("");
        conversing.onMessage(text("22", SELF, "oi", true));
        String ownReply = gateway.sent.get(0)[1];

        conversing.onMessage(text("23", SELF, ownReply.replace(". ", ".\n"), true));

        assertEquals(1, gateway.sent.size());
    }

    @Test
    void signsTheReplyInItalicsButDoesNotSpeakTheSignature() {
        List<String> spoken = new ArrayList<>();
        BotSettings signed = new BotSettings("/", "🤖", SELF, Set.of(FRIEND), "Assistente Tonhão");
        new Bot(gateway, handlers, new OwnerOnlyPolicy(signed.allowedNumbers()), signed,
                new FakeVoice(false, spoken)).onMessage(text("25", FRIEND, "/eco *olá*", false));

        assertEquals("🤖 *olá*\n\n— _Assistente Tonhão_", gateway.sent.get(0)[1]);
        assertEquals(List.of("olá"), spoken);
    }

    @Test
    void doesNotAnswerItsOwnFormattedReplyReadBack() {
        BotSettings signed = new BotSettings("/", "", SELF, Set.of(FRIEND), "Assistente Tonhão");
        Bot signedBot = new Bot(gateway, handlers, new OwnerOnlyPolicy(signed.allowedNumbers()), signed);
        signedBot.onMessage(text("26", SELF, "/eco *oi*", true));

        // Na tela o WhatsApp mostra o negrito e o itálico sem os asteriscos e sublinhados.
        signedBot.onMessage(text("27", SELF, "oi\n— Assistente Tonhão", true));

        assertEquals(1, gateway.sent.size());
    }

    @Test
    void announcesTheWaitBeforeAnsweringAVoiceMessage() {
        List<String> spoken = new ArrayList<>();
        Bot waiting = new Bot(gateway, handlers, new OwnerOnlyPolicy(settings.allowedNumbers()), settings,
                new FakeVoice(false, spoken));
        waiting.announceWaitWith(() -> "Só um instante.");

        waiting.onMessage(voice("28", FRIEND, false, new AudioAttachment(new byte[] {1}, "audio/ogg")));

        assertEquals(2, gateway.sent.size());
        assertEquals("⏳ _Só um instante._", gateway.sent.get(0)[1]);
        assertTrue(gateway.sent.get(1)[1].contains("segunda via"), gateway.sent.get(1)[1]);
        assertEquals(1, gateway.audios.size(), "o aviso vai só por escrito, para não atrasar a resposta");
    }

    @Test
    void doesNotAnnounceTheWaitForText() {
        bot.announceWaitWith(() -> "Só um instante.");

        bot.onMessage(text("29", SELF, "/ping", true));

        assertEquals(1, gateway.sent.size());
    }

    @Test
    void commandsStillWorkNextToTheConversation() {
        conversingBot("🤖").onMessage(text("24", SELF, "/ping", true));

        assertTrue(gateway.sent.get(0)[1].startsWith("🤖 pong"));
    }
}
