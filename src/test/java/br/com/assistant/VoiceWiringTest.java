package br.com.assistant;

import br.com.assistant.config.AppConfig;
import br.com.assistant.config.AppConfig.VoiceSettings;
import br.com.assistant.speech.SystemTextToSpeech;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.lang.reflect.Method;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Garante que a montagem da resposta falada no {@link App} responde aos cenários possíveis:
 * com chave do Azure, só com a voz do sistema, e desligada.
 */
class VoiceWiringTest {

    private static Object buildTextToSpeech(VoiceSettings settings) throws Exception {
        Method m = App.class.getDeclaredMethod("buildTextToSpeech", VoiceSettings.class);
        m.setAccessible(true);
        return m.invoke(null, settings);
    }

    private static String nameOf(Object voice) throws Exception {
        return (String) voice.getClass().getMethod("name").invoke(voice);
    }

    private static VoiceSettings settingsFrom(Properties props) {
        props.setProperty("bot.self-number", "5582999999999");
        return AppConfig.fromProperties(props).voice();
    }

    @Test
    void comesEnabledByDefault() {
        VoiceSettings v = settingsFrom(new Properties());

        assertTrue(v.enabled());
        assertFalse(v.azureEnabled());
        assertEquals(600, v.maxChars());
    }

    @Test
    void turningItOffAnswersOnlyInWriting() throws Exception {
        Properties props = new Properties();
        props.setProperty("voice.enabled", "false");
        props.setProperty("azure.speech-key", "chave-azure");

        assertNull(buildTextToSpeech(settingsFrom(props)));
    }

    /** Com a chave do Azure, a voz do Antonio vai na frente e a do sistema fica de reserva. */
    @Test
    @EnabledOnOs({OS.WINDOWS, OS.MAC})
    void putsAzureAheadOfTheSystemVoice() throws Exception {
        Properties props = new Properties();
        props.setProperty("azure.speech-key", "chave-azure");

        VoiceSettings v = settingsFrom(props);
        assertTrue(v.azureEnabled());
        assertEquals("pt-BR-AntonioNeural", v.azureVoice());
        assertEquals("brazilsouth", v.azureRegion());

        assertEquals("fallback(azure,sistema)", nameOf(buildTextToSpeech(v)));
    }

    /**
     * A NVIDIA serve só para transcrever: mesmo com a chave dela preenchida, a resposta falada
     * não passa por ela.
     */
    @Test
    @EnabledOnOs({OS.WINDOWS, OS.MAC})
    void neverSpeaksThroughNvidia() throws Exception {
        Properties props = new Properties();
        props.setProperty("nvidia.api-key", "chave-nvidia");

        Object voice = buildTextToSpeech(settingsFrom(props));

        assertNotNull(voice);
        assertEquals("sistema", nameOf(voice));
    }

    @Test
    void usesAMaleBrazilianVoiceOnWindowsByDefault() {
        assertEquals("Microsoft Daniel", SystemTextToSpeech.DEFAULT_WINDOWS_VOICE);
    }
}
