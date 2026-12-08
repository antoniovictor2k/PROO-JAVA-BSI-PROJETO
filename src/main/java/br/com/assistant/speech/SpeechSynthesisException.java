package br.com.assistant.speech;

/** Erro ao transformar texto em áudio (voz indisponível, processo falhou, rede). */
public class SpeechSynthesisException extends RuntimeException {

    public SpeechSynthesisException(String message) {
        super(message);
    }

    public SpeechSynthesisException(String message, Throwable cause) {
        super(message, cause);
    }
}
