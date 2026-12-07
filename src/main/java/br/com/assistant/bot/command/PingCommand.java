package br.com.assistant.bot.command;

/** Teste rápido para saber se o bot está vivo. */
public class PingCommand implements Command {

    @Override
    public String name() {
        return "ping";
    }

    @Override
    public String description() {
        return "verifica se o bot está funcionando";
    }

    @Override
    public String execute(CommandInput input) {
        return "pong 🏓 Estou online!";
    }
}
