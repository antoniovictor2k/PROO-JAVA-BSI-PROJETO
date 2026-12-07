package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.function.LongConsumer;

/**
 * Repete a transcrição quando a falha é temporária (padrão Decorator).
 *
 * Os servidores do Gemini e do Groq devolvem 429 (limite de uso) e 503 (sobrecarga)
 * com frequência, e esses erros costumam passar em poucos segundos. Em vez de desistir
 * na primeira tentativa, este decorador espera um pouco e tenta de novo, dobrando a
 * espera a cada rodada (backoff): 2s, 4s, 8s...
 *
 * Erros permanentes (chave inválida, modelo inexistente) não são repetidos.
 */
public class RetryingSpeechToText implements SpeechToText {

    private static final Logger log = LoggerFactory.getLogger(RetryingSpeechToText.class);

    private final SpeechToText delegate;
    private final int maxAttempts;
    private final Duration initialDelay;
    private final LongConsumer sleeper;

    public RetryingSpeechToText(SpeechToText delegate, int maxAttempts, Duration initialDelay) {
        this(delegate, maxAttempts, initialDelay, RetryingSpeechToText::sleep);
    }

    /** Permite trocar a espera nos testes, para não deixá-los lentos. */
    RetryingSpeechToText(SpeechToText delegate, int maxAttempts, Duration initialDelay, LongConsumer sleeper) {
        this.delegate = delegate;
        this.maxAttempts = Math.max(maxAttempts, 1);
        this.initialDelay = initialDelay;
        this.sleeper = sleeper;
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public String transcribe(AudioAttachment audio) {
        long delayMs = Math.max(initialDelay.toMillis(), 0);
        TranscriptionException last = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return delegate.transcribe(audio);
            } catch (TranscriptionException e) {
                last = e;
                // Erro permanente: insistir só gastaria tempo.
                if (!e.isRetryable() || attempt == maxAttempts) {
                    throw e;
                }
                log.warn("Transcrição: tentativa {}/{} falhou ({}); tentando de novo em {} ms",
                        attempt, maxAttempts, e.getMessage(), delayMs);
                sleeper.accept(delayMs);
                delayMs *= 2;
            }
        }
        throw last; // inalcançável: o laço sempre devolve ou lança
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TranscriptionException("Transcrição interrompida", false, e);
        }
    }
}
