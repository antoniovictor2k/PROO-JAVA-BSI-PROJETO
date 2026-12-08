package br.com.assistant;

import br.com.assistant.config.AppConfig;
import br.com.assistant.config.AppConfig.TranscriptionSettings;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConverter;
import br.com.assistant.transcription.NvidiaSpeechToText;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Garante que a montagem do pipeline de transcrição no {@link App} responde aos cenários
 * possíveis: só NVIDIA, NVIDIA com o Vosk de reserva, e nada configurado.
 */
class TranscriptionWiringTest {

    /** Conversor falso: os testes não abrem navegador. */
    private static final AudioConverter CONVERTER = new AudioConverter() {
        @Override
        public AudioAttachment toWav16kMono(AudioAttachment source) {
            return source;
        }
    };

    private static Object buildSpeechToText(TranscriptionSettings settings) throws Exception {
        Method m = App.class.getDeclaredMethod("buildSpeechToText",
                TranscriptionSettings.class, AudioConverter.class);
        m.setAccessible(true);
        return m.invoke(null, settings, CONVERTER);
    }

    private static String nameOf(Object speechToText) throws Exception {
        return (String) speechToText.getClass().getMethod("name").invoke(speechToText);
    }

    private static TranscriptionSettings loadFrom(Properties props) {
        props.setProperty("bot.self-number", "5582999999999");
        // Sem o modelo local: os testes não devem baixar nada nem depender de internet.
        props.putIfAbsent("vosk.enabled", "false");
        return AppConfig.fromProperties(props).transcription();
    }

    @Test
    void onlyNvidia() throws Exception {
        Properties props = new Properties();
        props.setProperty("nvidia.api-key", "chave-nvidia");

        TranscriptionSettings t = loadFrom(props);
        assertTrue(t.nvidiaEnabled());

        Object stt = buildSpeechToText(t);
        assertNotNull(stt);
        assertEquals("nvidia", nameOf(stt));
    }

    @Test
    void noKeyAndNoLocalModelDisablesTranscription() throws Exception {
        TranscriptionSettings t = loadFrom(new Properties());
        assertFalse(t.anyEnabled());

        assertNull(buildSpeechToText(t));
    }

    @Test
    void voskIsEnabledByDefault() {
        Properties props = new Properties();
        props.setProperty("bot.self-number", "5582999999999");

        TranscriptionSettings t = AppConfig.fromProperties(props).transcription();
        // Sem nenhuma chave, a transcrição local ainda deixa o bot utilizável.
        assertTrue(t.voskEnabled());
        assertTrue(t.anyEnabled());
        assertEquals(AppConfig.DEFAULT_VOSK_MODEL_URL, t.voskModelUrl());
    }

    @Test
    void usesPortugalAsTheDefaultLanguage() {
        Properties props = new Properties();
        props.setProperty("nvidia.api-key", "chave-nvidia");

        // O modelo hospedado recusa pt-BR com HTTP 404.
        assertEquals(NvidiaSpeechToText.DEFAULT_LANGUAGE, loadFrom(props).nvidiaLanguage());
        assertEquals("pt-PT", NvidiaSpeechToText.DEFAULT_LANGUAGE);
    }
}
