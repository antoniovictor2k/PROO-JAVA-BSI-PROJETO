package br.com.assistant.conversation;

/** O serviço que interpreta as mensagens falhou (rede, chave, resposta inválida). */
public class IntentRecognitionException extends RuntimeException {

    public IntentRecognitionException(String message) {
        super(message);
    }

    public IntentRecognitionException(String message, Throwable cause) {
        super(message, cause);
    }
}
