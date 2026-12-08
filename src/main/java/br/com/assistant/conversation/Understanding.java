package br.com.assistant.conversation;

/**
 * Resultado da interpretação de uma mensagem.
 *
 * @param intent    o que o cliente quer
 * @param company   empresa citada, já com o nome oficial, ou null
 * @param cpf       CPF citado, só dígitos, ou null
 * @param corrected a frase com as palavras corrigidas (útil no log)
 * @param source    quem interpretou: "nvidia" ou "palavras-chave"
 */
public record Understanding(Intent intent, String company, String cpf, String corrected, String source) {

    public static Understanding unknown(String text, String source) {
        return new Understanding(Intent.UNKNOWN, null, null, text, source);
    }
}
