package br.com.assistant.bot.command;

/**
 * Um comando do bot (padrão Command).
 * Para criar um novo comando basta implementar esta interface
 * e registrá-lo no {@link CommandRegistry}.
 */
public interface Command {

    /** Nome digitado pelo usuário, sem o prefixo (ex.: "ping"). */
    String name();

    /** Descrição curta exibida no /ajuda. */
    String description();

    /** Executa o comando e devolve o texto da resposta. */
    String execute(CommandInput input);
}
