package br.com.assistant.messaging.selenium;

import br.com.assistant.messaging.IncomingMessage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebMessageTest {

    @Test
    void readsMessageSentByMe() {
        WebMessage message = new WebMessage("true_5598999999999@c.us_3EB0A1B2C3", "/ping");

        IncomingMessage incoming = message.toIncomingMessage();

        assertTrue(incoming.fromMe());
        assertEquals("5598999999999@c.us", incoming.chatId());
        assertEquals("5598999999999", incoming.contactNumber());
        assertEquals("/ping", incoming.text());
        assertEquals("true_5598999999999@c.us_3EB0A1B2C3", incoming.id());
    }

    @Test
    void readsMessageReceivedFromContact() {
        WebMessage message = new WebMessage("false_5598911112222@c.us_ABC123", "oi");

        assertFalse(message.fromMe());
        assertEquals("5598911112222", message.toIncomingMessage().contactNumber());
    }

    @Test
    void handlesLidChats() {
        WebMessage message = new WebMessage("true_123456789@lid_XYZ", "/eco teste");

        assertEquals("123456789@lid", message.chatId());
        assertTrue(message.fromMe());
    }

    @Test
    void usesChatNumberWhenDataIdDoesNotIncludeIt() {
        // Formato novo do WhatsApp Web: o data-id é só o código.
        WebMessage message = new WebMessage("3EB0ABC123", "/ping", true);

        IncomingMessage incoming = message.toIncomingMessage("5598999999999");

        assertTrue(incoming.fromMe());
        assertEquals("5598999999999", incoming.contactNumber());
    }

    @Test
    void carriesVoiceAndAudioAttachment() {
        br.com.assistant.messaging.AudioAttachment audio =
                new br.com.assistant.messaging.AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg");
        WebMessage message = new WebMessage("ID", "", true, true, null).withAudio(audio);

        IncomingMessage incoming = message.toIncomingMessage("5500000000000");

        assertTrue(incoming.voice());
        assertTrue(incoming.audio().isPresent());
        assertEquals("audio/ogg", incoming.audio().get().mimeType());
    }
}
