package br.com.assistant.bot;

import br.com.assistant.bot.command.CommandRegistry;
import br.com.assistant.bot.command.EchoCommand;
import br.com.assistant.bot.command.HelpCommand;
import br.com.assistant.bot.command.PingCommand;
import br.com.assistant.bot.policy.OwnerOnlyPolicy;
import br.com.assistant.config.AppConfig.BotSettings;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessagingGateway;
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
        bot = new Bot(gateway, commands, new OwnerOnlyPolicy(settings.allowedNumbers()), settings);
    }

    private static IncomingMessage message(String id, String number, String text, boolean fromMe) {
        return new IncomingMessage(id, number + "@s.whatsapp.net", number, "", text, fromMe, Instant.now());
    }

    @Test
    void answersOwnCommandOnSelfNumber() {
        bot.onMessage(message("1", SELF, "/ping", true));

        assertEquals(1, gateway.sent.size());
        assertEquals(SELF, gateway.sent.get(0)[0]);
        assertTrue(gateway.sent.get(0)[1].startsWith("🤖 pong"));
    }

    @Test
    void answersAllowedContact() {
        bot.onMessage(message("2", FRIEND, "/eco teste", false));

        assertEquals(FRIEND, gateway.sent.get(0)[0]);
        assertEquals("🤖 teste", gateway.sent.get(0)[1]);
    }

    @Test
    void ignoresStranger() {
        bot.onMessage(message("3", STRANGER, "/ping", false));

        assertTrue(gateway.sent.isEmpty());
    }

    @Test
    void ignoresPlainTextAndOwnReplies() {
        bot.onMessage(message("4", SELF, "bom dia", true));
        bot.onMessage(message("5", SELF, "🤖 pong 🏓 Estou online!", true));

        assertTrue(gateway.sent.isEmpty());
    }

    @Test
    void ignoresDuplicatedEvent() {
        bot.onMessage(message("6", SELF, "/ping", true));
        bot.onMessage(message("6", SELF, "/ping", true));

        assertEquals(1, gateway.sent.size());
    }

    @Test
    void explainsUnknownCommand() {
        bot.onMessage(message("7", SELF, "/xyz", true));

        assertTrue(gateway.sent.get(0)[1].contains("/ajuda"));
    }
}
