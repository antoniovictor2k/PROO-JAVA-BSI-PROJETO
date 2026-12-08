package br.com.assistant.bot.policy;

import br.com.assistant.messaging.IncomingMessage;

import java.util.Set;

/**
 * Permite as conversas listadas; com a lista vazia, permite todo mundo.
 *
 * Usada no Telegram, onde quem fala com o bot é identificado pelo número da conversa
 * (chat id), e não pelo telefone.
 */
public class AllowedChatsPolicy implements AccessPolicy {

    private final Set<String> allowed;

    public AllowedChatsPolicy(Set<String> allowed) {
        this.allowed = Set.copyOf(allowed);
    }

    @Override
    public boolean isAllowed(IncomingMessage message) {
        return allowed.isEmpty() || allowed.contains(message.contactNumber());
    }
}
