package br.com.assistant.bot.command;

/** Repete o texto enviado. Útil para testar a leitura de argumentos. */
public class EchoCommand implements Command {

    @Override
    public String name() {
        return "eco";
    }

    @Override
    public String description() {
        return "repete o texto enviado (ex.: /eco olá)";
    }

    @Override
    public String execute(CommandInput input) {
        return input.rawArgs().isEmpty()
                ? "Envie um texto depois do comando. Ex.: /eco olá"
                : input.rawArgs();
    }
}
