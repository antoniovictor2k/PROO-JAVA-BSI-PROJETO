package br.com.assistant.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppConfigTest {

    private static Properties baseProperties() {
        Properties props = new Properties();
        props.setProperty("bot.self-number", "+55 (98) 99999-9999");
        return props;
    }

    @Test
    void usesDefaults() {
        AppConfig config = AppConfig.fromProperties(baseProperties());

        assertEquals(Path.of("session"), config.sessionDir());
        assertEquals(Browser.CHROME, config.browser());
        assertEquals("/", config.bot().commandPrefix());
        assertEquals("5598999999999", config.bot().selfNumber());
        assertTrue(config.bot().allowedNumbers().isEmpty());
    }

    @Test
    void talksToClientsOnWhatsAppByDefault() {
        assertTrue(!AppConfig.fromProperties(baseProperties()).telegram().enabled());
    }

    @Test
    void readsTheTelegramChannel() {
        Properties props = baseProperties();
        props.setProperty("bot.channel", "Telegram");
        props.setProperty("telegram.bot-token", " 123:abc ");
        props.setProperty("telegram.allowed-chats", "42, ,  -100");

        AppConfig.TelegramSettings telegram = AppConfig.fromProperties(props).telegram();

        assertTrue(telegram.enabled());
        assertEquals("123:abc", telegram.token());
        assertEquals(Set.of("42", "-100"), telegram.allowedChats());
    }

    @Test
    void telegramNeedsAToken() {
        Properties props = baseProperties();
        props.setProperty("bot.channel", "telegram");

        assertThrows(ConfigException.class, () -> AppConfig.fromProperties(props));
    }

    @Test
    void rejectsAnUnknownChannel() {
        Properties props = baseProperties();
        props.setProperty("bot.channel", "sms");

        assertThrows(ConfigException.class, () -> AppConfig.fromProperties(props));
    }

    @Test
    void normalizesAllowedNumbers() {
        Properties props = baseProperties();
        props.setProperty("bot.allowed-numbers", "+55 98 91111-2222, , 5511933334444");

        AppConfig config = AppConfig.fromProperties(props);

        assertEquals(Set.of("5598911112222", "5511933334444"), config.bot().allowedNumbers());
    }

    @Test
    void acceptsEdgeAndRejectsUnknownBrowser() {
        Properties props = baseProperties();
        props.setProperty("whatsapp.browser", "Edge");
        assertEquals(Browser.EDGE, AppConfig.fromProperties(props).browser());

        props.setProperty("whatsapp.browser", "safari");
        assertThrows(ConfigException.class, () -> AppConfig.fromProperties(props));
    }

    @Test
    void requiresSelfNumber() {
        assertThrows(ConfigException.class, () -> AppConfig.fromProperties(new Properties()));
    }
}
