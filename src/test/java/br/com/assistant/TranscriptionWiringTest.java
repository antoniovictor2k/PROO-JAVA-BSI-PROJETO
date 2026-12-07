package br.com.assistant;

import br.com.assistant.config.AppConfig;
import br.com.assistant.config.AppConfig.TranscriptionSettings;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConverter;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Garante que a montagem do pipeline de transcrição no {@link App} responde aos três cenários pedidos:
 * só Gemini, Gemini + Groq, nenhuma chave.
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

    private static TranscriptionSettings loadFrom(Properties props) {
        props.setProperty("bot.self-number", "5582999999999");
        // Sem o modelo local: os testes não devem baixar 31 MB nem depender de internet.
        props.putIfAbsent("vosk.enabled", "false");
        AppConfig config = AppConfig.fromProperties(props);
        return config.transcription();
    }

    @Test
    void onlyGemini() throws Exception {
        Properties props = new Properties();
        props.setProperty("gemini.api-key", "chave-gemini");

        TranscriptionSettings t = loadFrom(props);
        assertTrue(t.geminiEnabled());
        assertTrue(!t.groqEnabled());

        Object stt = buildSpeechToText(t);
        assertNotNull(stt);
        assertEquals("gemini", stt.getClass().getMethod("name").invoke(stt));
    }

    @Test
    void geminiPlusGroqBuildsFallbackChain() throws Exception {
        Properties props = new Properties();
        props.setProperty("gemini.api-key", "chave-gemini");
        props.setProperty("groq.api-key", "chave-groq");

        TranscriptionSettings t = loadFrom(props);
        assertTrue(t.geminiEnabled());
        assertTrue(t.groqEnabled());

        Object stt = buildSpeechToText(t);
        assertNotNull(stt);
        String name = (String) stt.getClass().getMethod("name").invoke(stt);
        // O nome do fallback lista os provedores na ordem: gemini primeiro, groq depois.
        assertTrue(name.startsWith("fallback("));
        assertTrue(name.indexOf("gemini") < name.indexOf("groq"));
    }

    @Test
    void noKeysDisablesTranscription() throws Exception {
        TranscriptionSettings t = loadFrom(new Properties());
        assertTrue(!t.anyEnabled());

        Object stt = buildSpeechToText(t);
        assertNull(stt);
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
}
