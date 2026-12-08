package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SystemTextToSpeechTest {

    @Test
    void refusesTextThatIsEmpty() {
        TextToSpeech voice = new SystemTextToSpeech();

        assertThrows(SpeechSynthesisException.class, () -> voice.synthesize(""));
        assertThrows(SpeechSynthesisException.class, () -> voice.synthesize("   "));
        assertThrows(SpeechSynthesisException.class, () -> voice.synthesize(null));
    }

    @Test
    void announcesItselfInTheLogs() {
        assertEquals("sistema", new SystemTextToSpeech().name());
    }

    /**
     * Fala de verdade, usando a voz instalada na máquina. Só roda no Windows e no macOS
     * porque é onde existe uma voz; em outro sistema a síntese local nem é oferecida.
     */
    @Test
    @EnabledOnOs({OS.WINDOWS, OS.MAC})
    void speaksAndGivesBackAWav() {
        assertTrue(SystemTextToSpeech.isSupported());

        AudioAttachment audio = new SystemTextToSpeech().synthesize("Oi, boa noite!");

        assertEquals("audio/wav", audio.baseMimeType());
        assertEquals("wav", audio.fileExtension());
        // Um WAV começa com "RIFF" e traz "WAVE" logo depois do tamanho.
        assertEquals("RIFF", new String(Arrays.copyOfRange(audio.data(), 0, 4), StandardCharsets.US_ASCII));
        assertEquals("WAVE", new String(Arrays.copyOfRange(audio.data(), 8, 12), StandardCharsets.US_ASCII));
        // Meio segundo de fala a 16 kHz já passa de 10 mil bytes: garante que não veio mudo.
        assertTrue(audio.data().length > 10_000, "áudio curto demais: " + audio.data().length + " bytes");
    }

    /**
     * Acento e aspas chegam inteiros à voz: o texto viaja por arquivo, não pela linha
     * de comando, justamente para isso.
     */
    @Test
    @EnabledOnOs({OS.WINDOWS, OS.MAC})
    void handlesAccentsAndQuotes() {
        AudioAttachment audio = new SystemTextToSpeech()
                .synthesize("Você disse: \"três irmãos\" e não paguei a inscrição.");

        assertTrue(audio.data().length > 10_000);
    }
}
