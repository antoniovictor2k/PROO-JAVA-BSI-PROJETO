package br.com.assistant.bot.handler;

import br.com.assistant.messaging.IncomingMessage;

/**
 * Elo da cadeia de tratamento de mensagens (padrão Chain of Responsibility).
 *
 * O {@link br.com.assistant.bot.Bot} percorre os handlers em ordem. O primeiro cujo
 * {@link #canHandle} devolve true trata a mensagem; se nenhum tratar, nada é respondido.
 */
public interface MessageHandler {

    boolean canHandle(IncomingMessage message);

    String handle(IncomingMessage message);
}
