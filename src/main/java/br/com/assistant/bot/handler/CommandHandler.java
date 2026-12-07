package br.com.assistant.bot.handler;

import br.com.assistant.bot.command.Command;
import br.com.assistant.bot.command.CommandInput;
import br.com.assistant.bot.command.CommandRegistry;
import br.com.assistant.messaging.IncomingMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Trata mensagens de texto que começam com o prefixo de comando (ex.: /ping). */
public class CommandHandler implements MessageHandler {

    private static final Logger log = LoggerFactory.getLogger(CommandHandler.class);

    private final CommandRegistry commands;
    private final String prefix;

    public CommandHandler(CommandRegistry commands, String prefix) {
        this.commands = commands;
        this.prefix = prefix;
    }

    @Override
    public boolean canHandle(IncomingMessage message) {
        return message.hasText() && message.text().strip().startsWith(prefix);
    }

    @Override
    public String handle(IncomingMessage message) {
        CommandInput input = CommandInput.parse(message.text(), prefix);
        log.info("Comando recebido: {}{} {}", prefix, input.name(), input.rawArgs());

        return commands.find(input.name())
                .map(command -> execute(command, input))
                .orElse("Não conheci o comando \"" + input.name() + "\". Envie "
                        + prefix + "ajuda para ver a lista.");
    }

    private static String execute(Command command, CommandInput input) {
        try {
            return command.execute(input);
        } catch (RuntimeException e) {
            log.error("Falha ao executar o comando {}", command.name(), e);
            return "Desculpe, algo deu errado ao executar esse comando.";
        }
    }
}
