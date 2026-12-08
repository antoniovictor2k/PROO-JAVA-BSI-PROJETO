package br.com.assistant.bot.handler;

import br.com.assistant.company.CompanyBridge;
import br.com.assistant.messaging.IncomingMessage;

import java.util.Locale;

/**
 * Trata o comando da ponte com a empresa, como {@code /equatorial 1}: o texto depois do
 * comando vai para o WhatsApp da empresa, e as respostas dela chegam pela {@link CompanyBridge}.
 */
public class CompanyBridgeHandler implements MessageHandler {

    private final CompanyBridge bridge;
    private final String command;

    /** @param prefix prefixo dos comandos (ex.: "/") */
    public CompanyBridgeHandler(CompanyBridge bridge, String prefix) {
        this.bridge = bridge;
        this.command = prefix + bridge.company().toLowerCase(Locale.ROOT);
    }

    @Override
    public boolean canHandle(IncomingMessage message) {
        if (!message.hasText()) {
            return false;
        }
        String text = message.text().strip().toLowerCase(Locale.ROOT);
        return text.equals(command) || text.startsWith(command + " ");
    }

    @Override
    public String handle(IncomingMessage message) {
        String text = message.text().strip().substring(command.length()).strip();
        if (text.isEmpty()) {
            return "Use " + command + " seguido do que mandar para a " + bridge.company()
                    + ". Ex.: " + command + " oi";
        }
        bridge.send(message.contactNumber(), text);
        return "📨 Enviado para a *" + bridge.company() + "*: " + text;
    }

    /** O recibo vai só por escrito: falar "enviado" a cada passo só atrasaria a conversa. */
    @Override
    public br.com.assistant.bot.Reply reply(IncomingMessage message) {
        return new br.com.assistant.bot.Reply(handle(message), "");
    }
}
