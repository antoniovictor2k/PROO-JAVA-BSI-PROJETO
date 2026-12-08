package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FallbackTextToSpeechTest {

    /** Voz falsa: fala, ou falha sempre, registrando quem foi chamado. */
    private record FakeVoice(String name, boolean fails, List<String> calls) implements TextToSpeech {

        @Override
        public AudioAttachment synthesize(String text) {
            calls.add(name);
            if (fails) {
                throw new SpeechSynthesisException(name + " fora do ar");
            }
            return new AudioAttachment(name.getBytes(StandardCharsets.UTF_8), "audio/wav");
        }
    }

    @Test
    void usesTheFirstVoiceThatWorks() {
        List<String> calls = new ArrayList<>();
        TextToSpeech voice = new FallbackTextToSpeech(List.of(
                new FakeVoice("nvidia", false, calls),
                new FakeVoice("sistema", false, calls)));

        AudioAttachment audio = voice.synthesize("oi");

        assertEquals("nvidia", new String(audio.data(), StandardCharsets.UTF_8));
        assertEquals(List.of("nvidia"), calls);
    }

    @Test
    void fallsBackToTheSystemVoiceWhenTheCloudFails() {
        List<String> calls = new ArrayList<>();
        TextToSpeech voice = new FallbackTextToSpeech(List.of(
                new FakeVoice("nvidia", true, calls),
                new FakeVoice("sistema", false, calls)));

        AudioAttachment audio = voice.synthesize("oi");

        assertEquals("sistema", new String(audio.data(), StandardCharsets.UTF_8));
        assertEquals(List.of("nvidia", "sistema"), calls);
    }

    @Test
    void repeatsTheLastErrorWhenEveryVoiceFails() {
        List<String> calls = new ArrayList<>();
        TextToSpeech voice = new FallbackTextToSpeech(List.of(
                new FakeVoice("nvidia", true, calls),
                new FakeVoice("sistema", true, calls)));

        SpeechSynthesisException e = assertThrows(SpeechSynthesisException.class,
                () -> voice.synthesize("oi"));
        assertTrue(e.getMessage().contains("sistema"));
        assertEquals(List.of("nvidia", "sistema"), calls);
    }

    @Test
    void showsEveryVoiceInTheName() {
        List<String> calls = new ArrayList<>();
        TextToSpeech voice = new FallbackTextToSpeech(List.of(
                new FakeVoice("nvidia", false, calls),
                new FakeVoice("sistema", false, calls)));

        assertEquals("fallback(nvidia,sistema)", voice.name());
    }

    @Test
    void refusesAnEmptyChain() {
        assertThrows(IllegalArgumentException.class, () -> new FallbackTextToSpeech(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new FallbackTextToSpeech(null));
    }
}
