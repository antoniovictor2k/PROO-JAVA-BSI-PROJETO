package br.com.assistant.bot.handler;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.transcription.SpeechToText;
import br.com.assistant.transcription.TranscriptionException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AudioTranscriptionHandlerTest {

    private static final AudioAttachment AUDIO = new AudioAttachment(new byte[] {1, 2}, "audio/ogg");

    private static IncomingMessage voice(AudioAttachment audio) {
        return new IncomingMessage("id", "num@c.us", "5500000000000", "", "", true,
                Instant.now(), true, audio);
    }

    private static IncomingMessage text() {
        return new IncomingMessage("id", "num@c.us", "5500000000000", "", "oi", true, Instant.now());
    }

    @Test
    void acceptsOnlyVoiceMessages() {
        AudioTranscriptionHandler handler = new AudioTranscriptionHandler(null);

        assertTrue(handler.canHandle(voice(AUDIO)));
        assertFalse(handler.canHandle(text()));
    }

    @Test
    void returnsSetupHintWhenNoProviderConfigured() {
        AudioTranscriptionHandler handler = new AudioTranscriptionHandler(null);

        String reply = handler.handle(voice(AUDIO));

        assertTrue(reply.contains("Transcrição de áudio não configurada"));
        assertTrue(reply.contains("config.properties"));
    }

    @Test
    void transcribesAndPrefixesReply() {
        SpeechToText stub = new SpeechToText() {
            @Override public String name() { return "stub"; }
            @Override public String transcribe(AudioAttachment audio) { return "olá mundo"; }
        };

        AudioTranscriptionHandler handler = new AudioTranscriptionHandler(stub);

        assertEquals("Você disse: olá mundo", handler.handle(voice(AUDIO)));
    }

    @Test
    void warnsWhenDownloadFailed() {
        SpeechToText stub = new SpeechToText() {
            @Override public String name() { return "stub"; }
            @Override public String transcribe(AudioAttachment audio) { return "nunca chega"; }
        };

        AudioTranscriptionHandler handler = new AudioTranscriptionHandler(stub);

        String reply = handler.handle(voice(null));

        assertTrue(reply.contains("Não consegui ler esse áudio"));
    }

    @Test
    void reportsTranscriptionFailure() {
        SpeechToText failing = new SpeechToText() {
            @Override public String name() { return "stub"; }
            @Override public String transcribe(AudioAttachment audio) {
                throw new TranscriptionException("tempo esgotado", true);
            }
        };

        AudioTranscriptionHandler handler = new AudioTranscriptionHandler(failing);

        String reply = handler.handle(voice(AUDIO));

        assertTrue(reply.contains("Não consegui transcrever"));
    }
}
