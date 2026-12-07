package br.com.assistant.bot;

import br.com.assistant.bot.handler.MessageHandler;
import br.com.assistant.bot.policy.AccessPolicy;
import br.com.assistant.config.AppConfig.BotSettings;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessageListener;
import br.com.assistant.messaging.MessagingGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Núcleo do bot: recebe mensagens e repassa à cadeia de handlers.
 *
 * Fluxo: duplicada? -> tem permissão? -> primeiro handler que aceita trata -> responde.
 * Os handlers são percorridos em ordem (Chain of Responsibility).
 */
public class Bot implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(Bot.class);

    private final MessagingGateway gateway;
    private final List<MessageHandler> handlers;
    private final AccessPolicy accessPolicy;
    private final BotSettings settings;
    private final RecentMessageIds processedIds = new RecentMessageIds(500);

    public Bot(MessagingGateway gateway, List<MessageHandler> handlers,
               AccessPolicy accessPolicy, BotSettings settings) {
        this.gateway = gateway;
        this.handlers = List.copyOf(handlers);
        this.accessPolicy = accessPolicy;
        this.settings = settings;
    }

    @Override
    public void onMessage(IncomingMessage message) {
        MessageHandler handler = pickHandler(message);
        if (handler == null) {
            return; // nenhum handler reconheceu a mensagem (ex.: texto comum do dia a dia)
        }
        if (!processedIds.add(message.id())) {
            log.debug("Mensagem {} já processada, ignorando", message.id());
            return;
        }
        if (!accessPolicy.isAllowed(message)) {
            log.info("Mensagem ignorada: número {} não autorizado", message.contactNumber());
            return;
        }

        String reply = runHandler(handler, message);
        if (reply == null || reply.isEmpty()) {
            return;
        }
        gateway.sendText(replyTarget(message), format(reply));
    }

    private MessageHandler pickHandler(IncomingMessage message) {
        for (MessageHandler handler : handlers) {
            if (handler.canHandle(message)) {
                return handler;
            }
        }
        return null;
    }

    private static String runHandler(MessageHandler handler, IncomingMessage message) {
        try {
            return handler.handle(message);
        } catch (RuntimeException e) {
            log.error("Falha no handler {} ao tratar a mensagem {}",
                    handler.getClass().getSimpleName(), message.id(), e);
            return "Desculpe, algo deu errado ao tratar essa mensagem.";
        }
    }

    /**
     * Mensagens enviadas pela própria conta (ex.: conversa "Você" do WhatsApp)
     * são respondidas no número da conta; as demais, para quem enviou.
     */
    private String replyTarget(IncomingMessage message) {
        return message.fromMe() ? settings.selfNumber() : message.contactNumber();
    }

    private String format(String reply) {
        String prefix = settings.replyPrefix();
        return prefix.isEmpty() ? reply : prefix + " " + reply;
    }
}
