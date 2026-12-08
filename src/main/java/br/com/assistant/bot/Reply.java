package br.com.assistant.bot;

/**
 * Resposta do bot: o texto que vai escrito e o que vai falado no áudio.
 *
 * A versão escrita pode ter resumo em tópicos e formatação do WhatsApp; a falada fica só com
 * as frases, para o áudio soar como uma pessoa falando.
 */
public record Reply(String text, String spoken) {

    /** Mesmo texto escrito e falado. */
    public static Reply of(String text) {
        return text == null ? null : new Reply(text, text);
    }
}
