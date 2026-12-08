package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Cadeia de vozes: tenta uma por vez, na ordem informada (Chain of Responsibility).
 *
 * É o espelho de {@link br.com.assistant.transcription.FallbackSpeechToText}, só que
 * sem circuit breaker: a síntese roda uma vez por resposta, e a voz do sistema, que vem
 * por último, não falha por rede. Se todas falharem, repassa o último erro.
 */
public class FallbackTextToSpeech implements TextToSpeech {

    private static final Logger log = LoggerFactory.getLogger(FallbackTextToSpeech.class);

    private final List<TextToSpeech> voices;

    public FallbackTextToSpeech(List<TextToSpeech> voices) {
        if (voices == null || voices.isEmpty()) {
            throw new IllegalArgumentException("Informe pelo menos uma voz");
        }
        this.voices = List.copyOf(voices);
    }

    @Override
    public String name() {
        List<String> names = new ArrayList<>();
        voices.forEach(voice -> names.add(voice.name()));
        return "fallback(" + String.join(",", names) + ")";
    }

    @Override
    public AudioAttachment synthesize(String text) {
        SpeechSynthesisException lastError = null;

        for (TextToSpeech voice : voices) {
            try {
                AudioAttachment audio = voice.synthesize(text);
                log.debug("Síntese: voz {} respondeu", voice.name());
                return audio;
            } catch (SpeechSynthesisException e) {
                lastError = e;
                log.warn("Síntese: voz {} falhou ({})", voice.name(), e.getMessage());
            }
        }

        throw lastError != null
                ? lastError
                : new SpeechSynthesisException("Nenhuma voz disponível no momento");
    }
}
