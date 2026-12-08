package br.com.assistant.messaging.selenium;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WhatsAppWebPageTest {

    @Test
    void sendsPlayableAudioThroughTheAudioItem() {
        assertEquals(WhatsAppWebPage.AUDIO_MENU_LABELS, WhatsAppWebPage.menuLabelsFor(Path.of("resposta.ogg")));
        assertEquals(WhatsAppWebPage.AUDIO_MENU_LABELS, WhatsAppWebPage.menuLabelsFor(Path.of("resposta.MP3")));
    }

    /**
     * O WhatsApp descarta WAV escolhido pelo item "Áudio" sem dizer nada. Pela voz do sistema,
     * que só gera WAV, o arquivo tem que ir como documento.
     */
    @Test
    void sendsWavAsADocument() {
        assertEquals(WhatsAppWebPage.DOCUMENT_MENU_LABELS, WhatsAppWebPage.menuLabelsFor(Path.of("resposta.wav")));
    }

    @Test
    void prefersTheAudioItemAndFallsBackToDocument() {
        assertEquals("audio", WhatsAppWebPage.AUDIO_MENU_LABELS.get(0));
        assertEquals(java.util.List.of("audio", "document", "documento"), WhatsAppWebPage.AUDIO_MENU_LABELS);
    }
}
