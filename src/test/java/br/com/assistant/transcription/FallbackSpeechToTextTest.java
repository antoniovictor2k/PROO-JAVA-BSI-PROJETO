package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FallbackSpeechToTextTest {

    private static final AudioAttachment AUDIO = new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg");

    /** Provedor controlável: pode dar sucesso, lançar erro recuperável ou irrecuperável. */
    private static final class ControllableProvider implements SpeechToText {
        private final String name;
        private String result = "ok";
        private TranscriptionException failure;
        final AtomicInteger calls = new AtomicInteger();

        ControllableProvider(String name) {
            this.name = name;
        }

        void succeedWith(String text) {
            this.result = text;
            this.failure = null;
        }

        void failWith(TranscriptionException e) {
            this.failure = e;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String transcribe(AudioAttachment audio) {
            calls.incrementAndGet();
            if (failure != null) {
                throw failure;
            }
            return result;
        }
    }

    /** Relógio ajustável, para controlar a pausa do circuit breaker. */
    private static final class AdjustableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void usesFirstProviderWhenItSucceeds() {
        ControllableProvider gemini = new ControllableProvider("gemini");
        gemini.succeedWith("olá");
        ControllableProvider groq = new ControllableProvider("groq");

        FallbackSpeechToText fallback = new FallbackSpeechToText(
                List.of(gemini, groq), Duration.ofSeconds(60), new AdjustableClock());

        assertEquals("olá", fallback.transcribe(AUDIO));
        assertEquals(1, gemini.calls.get());
        assertEquals(0, groq.calls.get());
    }

    @Test
    void movesToReserveWhenPrimaryReturns429() {
        ControllableProvider gemini = new ControllableProvider("gemini");
        gemini.failWith(new TranscriptionException("HTTP 429", true));
        ControllableProvider groq = new ControllableProvider("groq");
        groq.succeedWith("ok via groq");

        FallbackSpeechToText fallback = new FallbackSpeechToText(
                List.of(gemini, groq), Duration.ofSeconds(60), new AdjustableClock());

        assertEquals("ok via groq", fallback.transcribe(AUDIO));
        assertEquals(1, gemini.calls.get());
        assertEquals(1, groq.calls.get());
    }

    @Test
    void keepsPrimaryInCooldownForSixtySeconds() {
        ControllableProvider gemini = new ControllableProvider("gemini");
        gemini.failWith(new TranscriptionException("HTTP 429", true));
        ControllableProvider groq = new ControllableProvider("groq");
        groq.succeedWith("ok via groq");

        AdjustableClock clock = new AdjustableClock();
        FallbackSpeechToText fallback = new FallbackSpeechToText(
                List.of(gemini, groq), Duration.ofSeconds(60), clock);

        fallback.transcribe(AUDIO);

        // Durante a pausa, o Gemini é ignorado e o Groq segue respondendo.
        clock.advance(Duration.ofSeconds(30));
        assertEquals("ok via groq", fallback.transcribe(AUDIO));
        assertEquals(1, gemini.calls.get());
        assertEquals(2, groq.calls.get());

        // Passada a pausa, o Gemini é tentado de novo.
        clock.advance(Duration.ofSeconds(31));
        gemini.succeedWith("agora funcionou");
        assertEquals("agora funcionou", fallback.transcribe(AUDIO));
        assertEquals(2, gemini.calls.get());
    }

    @Test
    void doesNotPauseOnNonRetryableError() {
        ControllableProvider gemini = new ControllableProvider("gemini");
        gemini.failWith(new TranscriptionException("HTTP 400", false));
        ControllableProvider groq = new ControllableProvider("groq");
        groq.succeedWith("ok");

        AdjustableClock clock = new AdjustableClock();
        FallbackSpeechToText fallback = new FallbackSpeechToText(
                List.of(gemini, groq), Duration.ofSeconds(60), clock);

        fallback.transcribe(AUDIO);
        // Sem pausa: o Gemini é tentado de novo imediatamente.
        gemini.succeedWith("ok");
        fallback.transcribe(AUDIO);
        assertEquals(2, gemini.calls.get());
    }

    @Test
    void propagatesLastErrorWhenAllFail() {
        ControllableProvider gemini = new ControllableProvider("gemini");
        gemini.failWith(new TranscriptionException("HTTP 429", true));
        ControllableProvider groq = new ControllableProvider("groq");
        groq.failWith(new TranscriptionException("HTTP 500", true));

        FallbackSpeechToText fallback = new FallbackSpeechToText(
                List.of(gemini, groq), Duration.ofSeconds(60), new AdjustableClock());

        TranscriptionException thrown = assertThrows(TranscriptionException.class,
                () -> fallback.transcribe(AUDIO));
        assertEquals("HTTP 500", thrown.getMessage());
    }
}
