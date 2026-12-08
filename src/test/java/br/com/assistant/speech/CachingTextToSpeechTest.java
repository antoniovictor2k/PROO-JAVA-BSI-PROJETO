package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CachingTextToSpeechTest {

    /** Voz que conta quantas vezes foi chamada. */
    private static final class CountingVoice implements TextToSpeech {
        final AtomicInteger calls = new AtomicInteger();
        final String name;

        CountingVoice(String name) {
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public AudioAttachment synthesize(String text) {
            calls.incrementAndGet();
            return new AudioAttachment((name + ":" + text).getBytes(StandardCharsets.UTF_8), "audio/wav");
        }
    }

    @Test
    void generatesEachPhraseOnlyOnce() {
        CountingVoice voice = new CountingVoice("sistema");
        CachingTextToSpeech cache = new CachingTextToSpeech(voice, null);

        cache.synthesize("Oi!");
        cache.synthesize("Oi!");
        cache.synthesize("Tchau!");

        assertEquals(2, voice.calls.get());
    }

    @Test
    void keepsTheAudiosOnDiskForTheNextRun(@TempDir Path folder) {
        CountingVoice first = new CountingVoice("sistema");
        assertEquals(2, new CachingTextToSpeech(first, folder).warmUp(List.of("Oi!", "Tchau!")));

        CountingVoice second = new CountingVoice("sistema");
        AudioAttachment audio = new CachingTextToSpeech(second, folder).synthesize("Oi!");

        assertEquals(0, second.calls.get(), "a segunda execução não deveria gerar de novo");
        assertArrayEquals("sistema:Oi!".getBytes(StandardCharsets.UTF_8), audio.data());
        assertEquals("audio/wav", audio.baseMimeType());
    }

    @Test
    void changingTheVoiceDoesNotReuseTheOldAudio(@TempDir Path folder) {
        new CachingTextToSpeech(new CountingVoice("sistema"), folder).synthesize("Oi!");

        CountingVoice azure = new CountingVoice("azure");
        new CachingTextToSpeech(azure, folder).synthesize("Oi!");

        assertEquals(1, azure.calls.get());
    }
}
