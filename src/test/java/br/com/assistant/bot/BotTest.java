package br.com.assistant.bot;

import br.com.assistant.bot.command.CommandRegistry;
import br.com.assistant.bot.command.EchoCommand;
import br.com.assistant.bot.command.HelpCommand;
import br.com.assistant.bot.command.PingCommand;
import br.com.assistant.bot.handler.AudioTranscriptionHandler;
import br.com.assistant.bot.handler.CommandHandler;
import br.com.assistant.bot.handler.MessageHandler;
import br.com.assistant.bot.policy.OwnerOnlyPolicy;
import br.com.assistant.config.AppConfig.BotSettings;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessagingGateway;
import br.com.assistant.transcription.SpeechToText;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BotTest {

    private static final String SELF = "5598999999999";
    private static final String FRIEND = "5598911112222";
    private static final String STRANGER = "5511933334444";

    /** Gateway falso: guarda as mensagens em vez de enviar. */
    private static class FakeGateway implements MessagingGateway {
        final List<String[]> sent = new ArrayList<>();

        @Override
        public void sendText(String toNumber, String text) {
            sent.add(new String[] {toNumber, text});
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

    @BeforeEach
    void setUp() {
        gateway = new FakeGateway();
        BotSettings settings = new BotSettings("/", "🤖", SELF, Set.of(FRIEND));
        CommandRegistry commands = new CommandRegistry();
        commands.register(new PingCommand())
                .register(new EchoCommand())
                .register(new HelpCommand(commands, "/"));
        List<MessageHandler> handlers = List.of(
                new CommandHandler(commands, "/"),
                new AudioTranscriptionHandler(new FakeSpeechToText()));
        bot = new Bot(gateway, handlers, new OwnerOnlyPolicy(settings.allowedNumbers()), settings);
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
}
