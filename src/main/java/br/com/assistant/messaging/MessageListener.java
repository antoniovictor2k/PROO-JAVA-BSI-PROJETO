package br.com.assistant.messaging;

/** Observador de mensagens recebidas (padrão Observer). */
@FunctionalInterface
public interface MessageListener {

    void onMessage(IncomingMessage message);
}
