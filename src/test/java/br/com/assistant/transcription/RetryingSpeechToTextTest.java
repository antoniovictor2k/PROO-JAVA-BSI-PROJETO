package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Garante que erros temporários são repetidos e os permanentes, não. */
class RetryingSpeechToTextTest {

    private static final AudioAttachment AUDIO = new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg");

    /** Provedor falso: falha as primeiras {@code failures} chamadas e depois responde. */
    private static final class FlakyProvider implements SpeechToText {
        private final int failures;
        private final boolean retryable;
        private final AtomicInteger calls = new AtomicInteger();

        FlakyProvider(int failures, boolean retryable) {
            this.failures = failures;
            this.retryable = retryable;
        }

        @Override
        public String name() {
            return "falso";
        }

        @Override
        public String transcribe(AudioAttachment audio) {
            if (calls.incrementAndGet() <= failures) {
                throw new TranscriptionException("HTTP 503", retryable);
            }
            return "funcionou";
        }
    }

    @Test
    void retriesTemporaryFailureUntilItSucceeds() {
        FlakyProvider provider = new FlakyProvider(2, true);
        List<Long> waits = new ArrayList<>();
        RetryingSpeechToText retrying = new RetryingSpeechToText(provider, 4, Duration.ofMillis(100), waits::add);

        assertEquals("funcionou", retrying.transcribe(AUDIO));
        assertEquals(3, provider.calls.get());
        // A espera dobra a cada rodada.
        assertEquals(List.of(100L, 200L), waits);
    }

    @Test
    void doesNotRetryPermanentFailure() {
        FlakyProvider provider = new FlakyProvider(10, false);
        List<Long> waits = new ArrayList<>();
        RetryingSpeechToText retrying = new RetryingSpeechToText(provider, 4, Duration.ofMillis(100), waits::add);

        assertThrows(TranscriptionException.class, () -> retrying.transcribe(AUDIO));
        assertEquals(1, provider.calls.get());
        assertEquals(List.of(), waits);
    }

    @Test
    void givesUpAfterMaxAttempts() {
        FlakyProvider provider = new FlakyProvider(10, true);
        RetryingSpeechToText retrying = new RetryingSpeechToText(provider, 3, Duration.ofMillis(1), w -> { });

        assertThrows(TranscriptionException.class, () -> retrying.transcribe(AUDIO));
        assertEquals(3, provider.calls.get());
    }

    @Test
    void keepsProviderName() {
        RetryingSpeechToText retrying =
                new RetryingSpeechToText(new FlakyProvider(0, true), 3, Duration.ofMillis(1), w -> { });
        assertEquals("falso", retrying.name());
    }
}
