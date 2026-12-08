package br.com.assistant.conversation;

/**
 * A empresa pediu um dado que o cliente ainda não informou (ex.: número da instalação).
 *
 * O Tonhão pergunta ao cliente e tenta de novo, já com o dado.
 */
public class MissingDataException extends RuntimeException {

    private final String field;

    /** @param field nome do dado, em português, como vai aparecer na pergunta ao cliente */
    public MissingDataException(String field) {
        super("a empresa pediu: " + field);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
