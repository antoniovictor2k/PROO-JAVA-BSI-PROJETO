package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShortenedTextToSpeechTest {

    /** Voz falsa: guarda o texto que recebeu e devolve um áudio qualquer. */
    private static class RecordingVoice implements TextToSpeech {
        final AtomicReference<String> spoken = new AtomicReference<>();

        @Override
        public String name() {
            return "falsa";
        }

        @Override
        public AudioAttachment synthesize(String text) {
            spoken.set(text);
            return new AudioAttachment("RIFF".getBytes(StandardCharsets.US_ASCII), "audio/wav");
        }
    }

    @Test
    void leavesShortTextAlone() {
        RecordingVoice voice = new RecordingVoice();

        new ShortenedTextToSpeech(voice, 100).synthesize("Você disse: oi, boa noite!");

        assertEquals("Você disse: oi, boa noite!", voice.spoken.get());
    }

    @Test
    void cutsLongTextAndWarnsAboutTheRest() {
        RecordingVoice voice = new RecordingVoice();
        String longText = "palavra ".repeat(50);

        new ShortenedTextToSpeech(voice, 40).synthesize(longText);

        String spoken = voice.spoken.get();
        assertTrue(spoken.endsWith(ShortenedTextToSpeech.TRUNCATED_NOTE));
        assertTrue(spoken.length() < longText.length());
    }

    @Test
    void doesNotBreakAWordInHalf() {
        String spoken = ShortenedTextToSpeech.shorten(
                "primeira segunda terceira quarta quinta sexta", 30);

        String said = spoken.replace(ShortenedTextToSpeech.TRUNCATED_NOTE, "");
        // Todo pedaço falado tem que ser uma palavra inteira do texto original.
        assertFalse(said.endsWith("quar"));
        assertTrue(said.endsWith("terceira"), "cortou no meio da palavra: " + said);
    }

    @Test
    void aLimitOfZeroTurnsTheCutOff() {
        String longText = "palavra ".repeat(50);

        assertEquals(longText, ShortenedTextToSpeech.shorten(longText, 0));
        assertEquals(longText, ShortenedTextToSpeech.shorten(longText, -1));
    }

    @Test
    void keepsTheNameOfTheVoiceItWraps() {
        assertEquals("falsa", new ShortenedTextToSpeech(new RecordingVoice(), 10).name());
    }
}
