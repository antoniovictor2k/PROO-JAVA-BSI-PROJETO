package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cadeia de provedores de transcrição com circuit breaker simples.
 *
 * Tenta um provedor por vez, na ordem informada. Em caso de erro temporário (429, 5xx, timeout),
 * o provedor fica em "pausa" por {@code cooldown} segundos e o próximo é tentado.
 * Se todos falharem, lança {@link TranscriptionException} com a última causa.
 */
public class FallbackSpeechToText implements SpeechToText {

    private static final Logger log = LoggerFactory.getLogger(FallbackSpeechToText.class);

    private final List<SpeechToText> providers;
    private final Duration cooldown;
    private final Clock clock;
    private final Map<String, Instant> pausedUntil = new HashMap<>();

    public FallbackSpeechToText(List<SpeechToText> providers, Duration cooldown) {
        this(providers, cooldown, Clock.systemUTC());
    }

    /** Construtor com relógio controlado (usado nos testes). */
    FallbackSpeechToText(List<SpeechToText> providers, Duration cooldown, Clock clock) {
        if (providers == null || providers.isEmpty()) {
            throw new IllegalArgumentException("Informe pelo menos um provedor de transcrição");
        }
        this.providers = List.copyOf(providers);
        this.cooldown = cooldown == null ? Duration.ZERO : cooldown;
        this.clock = clock;
    }

    @Override
    public String name() {
        List<String> names = new ArrayList<>();
        providers.forEach(provider -> names.add(provider.name()));
        return "fallback(" + String.join(",", names) + ")";
    }

    @Override
    public String transcribe(AudioAttachment audio) {
        Instant now = clock.instant();
        TranscriptionException lastError = null;

        for (SpeechToText provider : providers) {
            Instant until = pausedUntil.get(provider.name());
            if (until != null && now.isBefore(until)) {
                log.info("Transcrição: provedor {} em pausa até {}; pulando", provider.name(), until);
                continue;
            }
            try {
                String text = provider.transcribe(audio);
                log.info("Transcrição: provedor {} respondeu", provider.name());
                return text;
            } catch (TranscriptionException e) {
                lastError = e;
                if (e.isRetryable() && !cooldown.isZero()) {
                    Instant resumeAt = clock.instant().plus(cooldown);
                    pausedUntil.put(provider.name(), resumeAt);
                    log.warn("Transcrição: provedor {} falhou ({}); pausado até {}",
                            provider.name(), e.getMessage(), resumeAt);
                } else {
                    log.warn("Transcrição: provedor {} falhou ({})", provider.name(), e.getMessage());
                }
            }
        }

        if (lastError != null) {
            throw lastError;
        }
        throw new TranscriptionException("Nenhum provedor disponível no momento", true);
    }
}
