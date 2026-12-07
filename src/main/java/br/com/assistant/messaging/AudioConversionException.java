package br.com.assistant.messaging;

/** Erro ao converter o áudio para o formato esperado pelo reconhecedor. */
public class AudioConversionException extends RuntimeException {

    public AudioConversionException(String message) {
        super(message);
    }

    public AudioConversionException(String message, Throwable cause) {
        super(message, cause);
    }
}
