package br.com.assistant.bot.policy;

import br.com.assistant.messaging.IncomingMessage;

import java.util.Set;

/**
 * Permite apenas o dono da conta (mensagens enviadas pela própria conta)
 * e os números listados em bot.allowed-numbers.
 */
public class OwnerOnlyPolicy implements AccessPolicy {

    private final Set<String> allowedNumbers;

    public OwnerOnlyPolicy(Set<String> allowedNumbers) {
        this.allowedNumbers = Set.copyOf(allowedNumbers);
    }

    @Override
    public boolean isAllowed(IncomingMessage message) {
        return message.fromMe() || allowedNumbers.contains(message.contactNumber());
    }
}
