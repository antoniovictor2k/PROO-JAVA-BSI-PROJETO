package br.com.assistant.bot;

import br.com.assistant.bot.handler.MessageHandler;
import br.com.assistant.bot.policy.AccessPolicy;
import br.com.assistant.config.AppConfig.BotSettings;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessageListener;
import br.com.assistant.messaging.MessagingGateway;
import br.com.assistant.speech.TextToSpeech;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Núcleo do bot: recebe mensagens e repassa à cadeia de handlers.
 *
 * Fluxo: duplicada? -> tem permissão? -> primeiro handler que aceita trata -> responde
 * por texto e, quando há voz configurada, também por áudio.
 * Os handlers são percorridos em ordem (Chain of Responsibility).
 */
public class Bot implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(Bot.class);

    private final MessagingGateway gateway;
    private final List<MessageHandler> handlers;
    private final AccessPolicy accessPolicy;
    private final BotSettings settings;
    /** Voz que repete a resposta em áudio. Null quando a síntese está desligada. */
    private final TextToSpeech voice;
    private final RecentMessageIds processedIds = new RecentMessageIds(500);
    /** Textos que o bot acabou de enviar: voltam como mensagens novas na conversa consigo mesmo. */
    private final RecentMessageIds sentTexts = new RecentMessageIds(50);

    /** Bot que responde só por texto. */
    public Bot(MessagingGateway gateway, List<MessageHandler> handlers,
               AccessPolicy accessPolicy, BotSettings settings) {
        this(gateway, handlers, accessPolicy, settings, null);
    }

    /** @param voice voz da resposta falada; null responde só por texto */
    public Bot(MessagingGateway gateway, List<MessageHandler> handlers,
               AccessPolicy accessPolicy, BotSettings settings, TextToSpeech voice) {
        this.gateway = gateway;
        this.handlers = List.copyOf(handlers);
        this.accessPolicy = accessPolicy;
        this.settings = settings;
        this.voice = voice;
    }

    @Override
    public void onMessage(IncomingMessage message) {
        if (message.fromMe() && message.hasText() && isOwnReply(message.text())) {
            return; // resposta do próprio bot lida de volta: responder criaria um laço
        }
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
        String target = replyTarget(message);
        String formatted = format(reply);
        sentTexts.add(normalize(formatted));
        gateway.sendText(target, formatted);
        speak(target, reply);
    }

    private boolean isOwnReply(String text) {
        return sentTexts.contains(normalize(text));
    }

    /** O WhatsApp devolve o texto com espaços e quebras de linha arrumados de outro jeito. */
    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    /**
     * Repete a resposta em áudio, quando há voz configurada.
     *
     * Fala o texto sem o prefixo decorativo, que é marca visual e não se lê em voz alta.
     * Se a síntese ou o envio falharem, a resposta escrita já foi entregue: anota o motivo
     * e segue, em vez de transformar um extra em erro para quem mandou a mensagem.
     */
    private void speak(String target, String reply) {
        if (voice == null) {
            return;
        }
        try {
            AudioAttachment audio = voice.synthesize(reply);
            gateway.sendAudio(target, audio);
        } catch (RuntimeException e) {
            log.warn("Não consegui responder em áudio pela voz {}: {}", voice.name(), e.getMessage());
        }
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
