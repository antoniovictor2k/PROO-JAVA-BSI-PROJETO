package br.com.assistant.messaging;

import java.time.Instant;

/**
 * Mensagem recebida, independente da biblioteca usada para conectar ao WhatsApp.
 *
 * @param id            identificador da mensagem no WhatsApp
 * @param chatId        JID da conversa (ex.: 5598999999999@s.whatsapp.net)
 * @param contactNumber número do contato da conversa, só dígitos
 * @param senderName    nome exibido de quem enviou (pode ser vazio)
 * @param text          texto da mensagem (vazio se não for texto)
 * @param fromMe        true se foi enviada pela própria conta conectada
 * @param timestamp     momento do envio
 */
public record IncomingMessage(String id, String chatId, String contactNumber, String senderName,
                              String text, boolean fromMe, Instant timestamp) {

    public boolean hasText() {
        return text != null && !text.isBlank();
    }
}
