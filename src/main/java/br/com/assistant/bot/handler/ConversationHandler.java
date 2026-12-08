package br.com.assistant.bot.handler;

import br.com.assistant.bot.Reply;
import br.com.assistant.conversation.Answer;
import br.com.assistant.conversation.Assistant;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.transcription.SpeechToText;
import br.com.assistant.transcription.TranscriptionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Conversa com o cliente: trata mensagens de voz e textos que não são comandos.
 *
 * O áudio é transcrito antes; depois, texto e áudio seguem o mesmo caminho até o
 * {@link Assistant}, que responde conforme o roteiro do Tonhão.
 */
public class ConversationHandler implements MessageHandler {

    private static final Logger log = LoggerFactory.getLogger(ConversationHandler.class);

    private final Assistant assistant;
    private final SpeechToText speechToText;
    private final String commandPrefix;
    private final String replyPrefix;

    /**
     * @param speechToText  transcrição; null quando não há nenhuma configurada
     * @param commandPrefix prefixo dos comandos, que ficam com o {@link CommandHandler}
     * @param replyPrefix   prefixo das respostas do bot, para não responder a si mesmo
     */
    public ConversationHandler(Assistant assistant, SpeechToText speechToText,
                               String commandPrefix, String replyPrefix) {
        this.assistant = assistant;
        this.speechToText = speechToText;
        this.commandPrefix = commandPrefix == null ? "" : commandPrefix;
        this.replyPrefix = replyPrefix == null ? "" : replyPrefix;
    }

    @Override
    public boolean canHandle(IncomingMessage message) {
        if (message.voice()) {
            return true;
        }
        if (!message.hasText()) {
            return false;
        }
        String text = message.text().strip();
        if (!commandPrefix.isEmpty() && text.startsWith(commandPrefix)) {
            return false;
        }
        // As respostas do próprio bot voltam como mensagens novas na conversa consigo mesmo.
        return replyPrefix.isEmpty() || !text.startsWith(replyPrefix);
    }

    @Override
    public String handle(IncomingMessage message) {
        Reply reply = reply(message);
        return reply == null ? null : reply.text();
    }

    @Override
    public Reply reply(IncomingMessage message) {
        String text;
        if (message.voice()) {
            text = transcribe(message);
            if (text == null || text.isBlank()) {
                return Reply.of(text == null ? notTranscribed()
                        : "Hmm, acho que o áudio ficou meio baixo. Pode mandar de novo?");
            }
        } else {
            text = message.text().strip();
        }
        Answer answer = assistant.reply(message.contactNumber(), message.senderName(), text);
        return new Reply(answer.written(), answer.spoken());
    }

    /** Texto do áudio; null se não deu para transcrever (o motivo fica no log). */
    private String transcribe(IncomingMessage message) {
        if (speechToText == null) {
            return null;
        }
        AudioAttachment audio = message.audio().orElse(null);
        if (audio == null) {
            log.warn("Áudio sem arquivo baixado: {}", message.id());
            return null;
        }
        try {
            String text = speechToText.transcribe(audio);
            log.info("Transcrição: \"{}\"", text);
            return text;
        } catch (TranscriptionException e) {
            log.error("Falha ao transcrever o áudio {}: {}", message.id(), e.getMessage());
            return null;
        }
    }

    private String notTranscribed() {
        if (speechToText == null) {
            return "Transcrição de áudio não configurada. Preencha nvidia.api-key ou deixe"
                    + " vosk.enabled=true no config.properties.";
        }
        return "Desculpa, não consegui ouvir esse áudio direito. Pode mandar de novo, ou escrever?";
    }
}
