package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NormalizingSpeechToTextTest {

    private static final AudioAttachment AUDIO = new AudioAttachment(new byte[] {1}, "audio/wav");

    /** Provedor de mentira que devolve sempre o mesmo texto. */
    private static SpeechToText saying(String text) {
        return new SpeechToText() {
            @Override
            public String name() {
                return "falso";
            }

            @Override
            public String transcribe(AudioAttachment audio) {
                return text;
            }
        };
    }

    @Test
    void punctuatesACpfThatCameAsPlainDigits() {
        // Formato que a NVIDIA devolve.
        SpeechToText provider = new NormalizingSpeechToText(saying("Meu CPF-52998224725."));

        assertEquals("Meu CPF-529.982.247-25.", provider.transcribe(AUDIO));
    }

    @Test
    void writesSpelledOutNumbersWithDigits() {
        // Formato que o Vosk devolve.
        SpeechToText provider = new NormalizingSpeechToText(
                saying("meu cpf e cinco dois nove nove oito dois dois quatro sete dois cinco"));

        assertEquals("meu cpf e 529.982.247-25", provider.transcribe(AUDIO));
    }

    @Test
    void leavesTextWithoutNumbersAlone() {
        SpeechToText provider = new NormalizingSpeechToText(saying("bom dia, tudo certo"));

        assertEquals("bom dia, tudo certo", provider.transcribe(AUDIO));
    }

    @Test
    void doesNothingTwiceOnTextAlreadyNormalized() {
        String ready = "meu cpf e 529.982.247-25";

        assertEquals(ready, NormalizingSpeechToText.normalize(NormalizingSpeechToText.normalize(ready)));
    }

    @Test
    void keepsTheNameOfTheProviderItWraps() {
        assertEquals("falso", new NormalizingSpeechToText(saying("x")).name());
    }
}
