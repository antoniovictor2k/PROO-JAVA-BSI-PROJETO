package br.com.assistant.bot.command;

import java.util.stream.Collectors;

/** Lista todos os comandos registrados. */
public class HelpCommand implements Command {

    private final CommandRegistry registry;
    private final String prefix;

    public HelpCommand(CommandRegistry registry, String prefix) {
        this.registry = registry;
        this.prefix = prefix;
    }

    @Override
    public String name() {
        return "ajuda";
    }

    @Override
    public String description() {
        return "mostra os comandos disponíveis";
    }

    @Override
    public String execute(CommandInput input) {
        String list = registry.all().stream()
                .map(command -> "• " + prefix + command.name() + " — " + command.description())
                .collect(Collectors.joining("\n"));
        return "Comandos disponíveis:\n" + list;
    }
}
