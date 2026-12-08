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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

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

        long started = System.nanoTime();
        Reply reply = runHandler(handler, message);
        if (reply == null || reply.text() == null || reply.text().isEmpty()) {
            return;
        }
        log.info("Resposta pronta em {} ms", (System.nanoTime() - started) / 1_000_000);

        // A voz já começa a ser gerada enquanto o texto é digitado: o áudio sai logo depois.
        CompletableFuture<AudioAttachment> audio = startSpeaking(reply.spoken());
        String target = replyTarget(message);
        String formatted = format(reply.text());
        sentTexts.add(normalize(formatted));
        gateway.sendText(target, formatted);
        sendSpoken(target, audio);
    }

    private boolean isOwnReply(String text) {
        return sentTexts.contains(normalize(text));
    }

    /**
     * O WhatsApp devolve o texto com espaços e quebras de linha arrumados de outro jeito, e
     * sem os asteriscos e sublinhados, que viram negrito e itálico na tela.
     */
    private static String normalize(String text) {
        return text.replaceAll("[*_~]", "").replaceAll("\\s+", " ").strip();
    }

    /** Texto como deve ser falado: sem as marcas de negrito e itálico do WhatsApp. */
    static String spoken(String reply) {
        return reply.replaceAll("[*_~]", "").replaceAll("[ \\t]+", " ").strip();
    }

    /**
     * Repete a resposta em áudio, quando há voz configurada.
     *
     * Fala o texto sem o prefixo decorativo, que é marca visual e não se lê em voz alta.
     * Se a síntese ou o envio falharem, a resposta escrita já foi entregue: anota o motivo
     * e segue, em vez de transformar um extra em erro para quem mandou a mensagem.
     */
    private CompletableFuture<AudioAttachment> startSpeaking(String reply) {
        if (voice == null) {
            return null;
        }
        String text = spoken(reply);
        return CompletableFuture.supplyAsync(() -> voice.synthesize(text));
    }

    private void sendSpoken(String target, CompletableFuture<AudioAttachment> pending) {
        if (pending == null) {
            return;
        }
        try {
            gateway.sendAudio(target, pending.join());
        } catch (CompletionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            log.warn("Não consegui responder em áudio pela voz {}: {}", voice.name(), cause.getMessage());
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

    private static Reply runHandler(MessageHandler handler, IncomingMessage message) {
        try {
            return handler.reply(message);
        } catch (RuntimeException e) {
            log.error("Falha no handler {} ao tratar a mensagem {}",
                    handler.getClass().getSimpleName(), message.id(), e);
            return Reply.of("Desculpe, algo deu errado ao tratar essa mensagem.");
        }
    }

    /**
     * Mensagens enviadas pela própria conta (ex.: conversa "Você" do WhatsApp)
     * são respondidas no número da conta; as demais, para quem enviou.
     */
    private String replyTarget(IncomingMessage message) {
        return message.fromMe() ? settings.selfNumber() : message.contactNumber();
    }

    /** Prefixo na frente e, embaixo, a assinatura em itálico. */
    private String format(String reply) {
        String prefix = settings.replyPrefix();
        String text = prefix.isEmpty() ? reply : prefix + " " + reply;
        String signature = settings.signature();
        return signature == null || signature.isBlank()
                ? text
                : text + "\n\n— _" + signature.strip() + "_";
    }
}
