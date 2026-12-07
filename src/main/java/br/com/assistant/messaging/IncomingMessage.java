package br.com.assistant.messaging;

import java.time.Instant;
import java.util.Optional;

/**
 * Mensagem recebida, independente da biblioteca usada para conectar ao WhatsApp.
 *
 * @param id              identificador da mensagem no WhatsApp
 * @param chatId          JID da conversa (ex.: 5598999999999@s.whatsapp.net)
 * @param contactNumber   número do contato da conversa, só dígitos
 * @param senderName      nome exibido de quem enviou (pode ser vazio)
 * @param text            texto da mensagem (vazio se não for texto)
 * @param fromMe          true se foi enviada pela própria conta conectada
 * @param timestamp       momento do envio
 * @param voice           true se a mensagem é de áudio/voz (mesmo que o arquivo não tenha sido baixado)
 * @param audioAttachment arquivo de áudio baixado, ou null se não houver ou se o download falhou
 */
public record IncomingMessage(String id, String chatId, String contactNumber, String senderName,
                              String text, boolean fromMe, Instant timestamp,
                              boolean voice, AudioAttachment audioAttachment) {

    /** Mensagem de texto (mantém compatível o código que já existia). */
    public IncomingMessage(String id, String chatId, String contactNumber, String senderName,
                           String text, boolean fromMe, Instant timestamp) {
        this(id, chatId, contactNumber, senderName, text, fromMe, timestamp, false, null);
    }

    public boolean hasText() {
        return text != null && !text.isBlank();
    }

    /** Arquivo de áudio, se a mensagem for de voz e o download tiver dado certo. */
    public Optional<AudioAttachment> audio() {
        return Optional.ofNullable(audioAttachment);
    }
}
