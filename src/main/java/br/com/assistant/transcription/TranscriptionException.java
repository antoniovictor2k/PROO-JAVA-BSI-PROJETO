package br.com.assistant.transcription;

/** Erro ao transcrever o áudio (rede, HTTP, resposta inválida). */
public class TranscriptionException extends RuntimeException {

    /** true quando o erro provavelmente é temporário (429, 5xx, timeout). */
    private final boolean retryable;

    public TranscriptionException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public TranscriptionException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
