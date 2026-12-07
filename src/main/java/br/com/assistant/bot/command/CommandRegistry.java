package br.com.assistant.bot.command;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Catálogo dos comandos disponíveis, buscados pelo nome. */
public class CommandRegistry {

    private final Map<String, Command> commands = new LinkedHashMap<>();

    public CommandRegistry register(Command command) {
        String key = command.name().toLowerCase(Locale.ROOT);
        if (commands.containsKey(key)) {
            throw new IllegalArgumentException("Comando já registrado: " + key);
        }
        commands.put(key, command);
        return this;
    }

    public Optional<Command> find(String name) {
        return Optional.ofNullable(commands.get(name.toLowerCase(Locale.ROOT)));
    }

    public Collection<Command> all() {
        return Collections.unmodifiableCollection(commands.values());
    }
}
