package br.com.assistant.messaging.selenium;

import br.com.assistant.config.PhoneNumbers;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;

import java.time.Instant;

/**
 * Mensagem lida da página do WhatsApp Web.
 *
 * @param dataId   valor do atributo data-id do balão. Formato antigo: {@code <fromMe>_<chatJid>_<id>},
 *                 ex.: {@code true_5598999999999@c.us_3EB0A1B2C3}. Versões novas podem trazer só o id.
 * @param text     texto exibido no balão (vazio para mensagens de voz)
 * @param outgoing true se o balão foi enviado pela própria conta
 * @param voice    true se o balão é de mensagem de voz
 * @param audio    arquivo de áudio baixado (ou null)
 */
record WebMessage(String dataId, String text, boolean outgoing, boolean voice, AudioAttachment audio) {

    WebMessage(String dataId, String text) {
        this(dataId, text, false, false, null);
    }

    WebMessage(String dataId, String text, boolean outgoing) {
        this(dataId, text, outgoing, false, null);
    }

    /** Cópia com um novo áudio anexado. */
    WebMessage withAudio(AudioAttachment newAudio) {
        return new WebMessage(dataId, text, outgoing, voice, newAudio);
    }

    boolean fromMe() {
        return outgoing || dataId.startsWith("true_");
    }

    /** JID da conversa (segunda parte do data-id), ou vazio se o formato não trouxer. */
    String chatId() {
        String[] parts = dataId.split("_", 3);
        return parts.length >= 2 ? parts[1] : "";
    }

    /** Converte para o modelo usado pelo bot. */
    IncomingMessage toIncomingMessage() {
        return toIncomingMessage("");
    }

    /**
     * Converte para o modelo usado pelo bot.
     *
     * @param chatNumber número da conversa aberta, usado quando o data-id não traz o número
     */
    IncomingMessage toIncomingMessage(String chatNumber) {
        String chatId = chatId();
        int at = chatId.indexOf('@');
        String number = PhoneNumbers.digitsOnly(at >= 0 ? chatId.substring(0, at) : chatId);
        if (number.isEmpty() && chatNumber != null) {
            number = chatNumber;
        }
        return new IncomingMessage(dataId, chatId, number, "", text, fromMe(), Instant.now(), voice, audio);
    }
}
