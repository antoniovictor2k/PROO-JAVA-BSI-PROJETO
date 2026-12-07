package br.com.assistant.config;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Configuração da aplicação, carregada do arquivo config.properties.
 *
 * @param sessionDir pasta onde a sessão do WhatsApp (perfil do navegador) fica salva
 * @param browser    navegador controlado pelo Selenium
 * @param bot        regras de funcionamento do bot
 * @param headless   true para rodar o navegador sem janela (só pelo terminal)
 */
public record AppConfig(Path sessionDir, Browser browser, BotSettings bot, boolean headless) {

    /** Regras de funcionamento do bot. */
    public record BotSettings(String commandPrefix, String replyPrefix,
                              String selfNumber, Set<String> allowedNumbers) { }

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
                parseNumbers(props.getProperty("bot.allowed-numbers", "")));

        boolean headless = Boolean.parseBoolean(props.getProperty("whatsapp.headless", "false").trim());

        return new AppConfig(sessionDir, browser, bot, headless);
    }

    private static String required(Properties props, String key) {
        String value = props.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new ConfigException("Configuração obrigatória ausente: " + key);
        }
        return value.trim();
    }

    private static Set<String> parseNumbers(String csv) {
        return Arrays.stream(csv.split(","))
                .map(PhoneNumbers::digitsOnly)
                .filter(number -> !number.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }
}
