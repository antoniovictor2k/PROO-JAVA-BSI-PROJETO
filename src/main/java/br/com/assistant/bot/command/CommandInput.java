package br.com.assistant.bot.command;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Comando já separado em nome e argumentos.
 * Ex.: "/eco olá mundo" -> name = "eco", rawArgs = "olá mundo", args = ["olá", "mundo"].
 */
public record CommandInput(String name, String rawArgs, List<String> args) {

    public static CommandInput parse(String text, String prefix) {
        String content = text.strip();
        if (content.startsWith(prefix)) {
            content = content.substring(prefix.length()).strip();
        }

        String[] parts = content.split("\\s+", 2);
        String name = parts[0].toLowerCase(Locale.ROOT);
        String rawArgs = parts.length > 1 ? parts[1].strip() : "";
        List<String> args = rawArgs.isEmpty() ? List.of() : Arrays.asList(rawArgs.split("\\s+"));

        return new CommandInput(name, rawArgs, List.copyOf(args));
    }
}
