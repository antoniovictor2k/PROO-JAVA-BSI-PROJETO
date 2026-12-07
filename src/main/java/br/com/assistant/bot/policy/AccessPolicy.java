package br.com.assistant.bot.policy;

import br.com.assistant.messaging.IncomingMessage;

/** Regra que decide quem pode usar o bot (padrão Strategy). */
public interface AccessPolicy {

    boolean isAllowed(IncomingMessage message);
}
