package br.com.assistant.conversation;

/**
 * Resposta do Tonhão em duas versões.
 *
 * @param written o que vai escrito, com a formatação do WhatsApp (negrito, resumo em tópicos)
 * @param spoken  o que vai falado: só as frases, sem resumo nem símbolos, para o áudio soar natural
 */
public record Answer(String written, String spoken) {

    /** Mesma frase escrita e falada. */
    public static Answer of(String text) {
        return new Answer(text, text);
    }

    /** Põe uma frase na frente das duas versões. */
    Answer prefixed(String sentence) {
        return new Answer(sentence + " " + written, sentence + " " + spoken);
    }
}
