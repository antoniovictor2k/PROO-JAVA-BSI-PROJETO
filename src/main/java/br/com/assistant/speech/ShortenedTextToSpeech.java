package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Encurta o texto antes de mandar sintetizar (padrão Decorator).
 *
 * Uma resposta longa vira um áudio longo, que ninguém ouve até o fim e ainda demora
 * para ser gerado e enviado. Este elo corta o texto num limite e avisa, em voz alta,
 * que o resto está escrito na mensagem — que foi enviada inteira, sem corte.
 */
public class ShortenedTextToSpeech implements TextToSpeech {

    private static final Logger log = LoggerFactory.getLogger(ShortenedTextToSpeech.class);

    /** Frase final quando o texto não coube: quem ouve sabe que falta coisa. */
    static final String TRUNCATED_NOTE = "... o resto está na mensagem escrita.";

    private final TextToSpeech delegate;
    private final int maxChars;

    public ShortenedTextToSpeech(TextToSpeech delegate, int maxChars) {
        this.delegate = delegate;
        this.maxChars = maxChars;
    }

    /** Voz que este decorador envolve. */
    public TextToSpeech delegate() {
        return delegate;
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public AudioAttachment synthesize(String text) {
        return delegate.synthesize(shorten(text, maxChars));
    }

    /**
     * Corta o texto no último espaço antes do limite, para não partir palavra no meio.
     *
     * Um limite zero ou negativo desliga o corte: quem configurou assim quer o texto todo.
     */
    static String shorten(String text, int maxChars) {
        if (text == null || maxChars <= 0 || text.length() <= maxChars) {
            return text;
        }
        String cut = text.substring(0, maxChars);
        int lastSpace = cut.lastIndexOf(' ');
        if (lastSpace > maxChars / 2) {
            cut = cut.substring(0, lastSpace);
        }
        log.debug("Texto de {} caracteres encurtado para {} antes de virar áudio",
                text.length(), cut.length());
        return cut.strip() + TRUNCATED_NOTE;
    }
}
