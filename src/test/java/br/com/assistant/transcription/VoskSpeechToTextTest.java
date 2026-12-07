package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConversionException;
import br.com.assistant.messaging.AudioConverter;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes que não dependem do modelo de voz (31 MB) nem de navegador:
 * verificam a conversão prévia e as mensagens de erro.
 */
class VoskSpeechToTextTest {

    private static final Path MISSING_MODEL = Path.of("build", "modelo-que-nao-existe");

    private static AudioAttachment wav(int payloadBytes) {
        return new AudioAttachment(new byte[44 + payloadBytes], "audio/wav");
    }

    @Test
    void isNamedVosk() {
        AudioConverter converter = source -> source;
        assertEquals("vosk", new VoskSpeechToText(MISSING_MODEL, converter).name());
    }

    @Test
    void convertsAudioThatIsNotWavYet() {
        AtomicInteger conversions = new AtomicInteger();
        AudioConverter converter = source -> {
            conversions.incrementAndGet();
            return wav(100);
        };
        VoskSpeechToText vosk = new VoskSpeechToText(MISSING_MODEL, converter);

        // Falha no modelo ausente, mas só depois de converter o áudio.
        assertThrows(TranscriptionException.class,
                () -> vosk.transcribe(new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg; codecs=opus")));
        assertEquals(1, conversions.get());
    }

    @Test
    void doesNotConvertAudioThatIsAlreadyWav() {
        AtomicInteger conversions = new AtomicInteger();
        AudioConverter converter = source -> {
            conversions.incrementAndGet();
            return source;
        };
        VoskSpeechToText vosk = new VoskSpeechToText(MISSING_MODEL, converter);

        assertThrows(TranscriptionException.class, () -> vosk.transcribe(wav(100)));
        assertEquals(0, conversions.get());
    }

    @Test
    void reportsMissingModelClearly() {
        VoskSpeechToText vosk = new VoskSpeechToText(MISSING_MODEL, source -> source);

        TranscriptionException e = assertThrows(TranscriptionException.class, () -> vosk.transcribe(wav(100)));
        assertTrue(e.getMessage().contains("modelo do Vosk não encontrado"));
        // Erro de instalação: insistir não resolve.
        assertTrue(!e.isRetryable());
    }

    @Test
    void rejectsEmptyAudio() {
        VoskSpeechToText vosk = new VoskSpeechToText(MISSING_MODEL, source -> source);

        TranscriptionException e = assertThrows(TranscriptionException.class, () -> vosk.transcribe(wav(0)));
        assertTrue(e.getMessage().contains("vazio"));
    }

    @Test
    void wrapsConversionFailure() {
        AudioConverter broken = source -> {
            throw new AudioConversionException("navegador fechado");
        };
        VoskSpeechToText vosk = new VoskSpeechToText(MISSING_MODEL, broken);

        TranscriptionException e = assertThrows(TranscriptionException.class,
                () -> vosk.transcribe(new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg")));
        assertTrue(e.getMessage().contains("navegador fechado"));
    }
}
