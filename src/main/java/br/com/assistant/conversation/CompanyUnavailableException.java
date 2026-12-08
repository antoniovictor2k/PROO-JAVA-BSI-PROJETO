package br.com.assistant.conversation;

/** A empresa não respondeu ou está fora do ar. */
public class CompanyUnavailableException extends RuntimeException {

    public CompanyUnavailableException(String message) {
        super(message);
    }
}
