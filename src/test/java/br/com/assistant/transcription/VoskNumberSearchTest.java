package br.com.assistant.transcription;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoskNumberSearchTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** CPF de teste, ditado digito a digito. */
    private static final String SPOKEN_VALID =
            "cinco dois nove nove oito dois dois quatro sete dois cinco";

    /** O mesmo CPF com um digito trocado: a conta nao fecha. */
    private static final String SPOKEN_WRONG =
            "cinco dois nove nove oito dois dois quatro sete dois seis";

    private static com.fasterxml.jackson.databind.JsonNode alternativesOf(String... texts) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < texts.length; i++) {
            json.append(i == 0 ? "" : ",").append("{\"text\":\"").append(texts[i]).append("\"}");
        }
        try {
            return JSON.readTree(json.append("]").toString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void asksForASecondPassWhenTheSentenceMentionsCpf() {
        assertTrue(VoskNumberSearch.looksLikeDocument("meu cpf e 5299822472"));
    }

    @Test
    void asksForASecondPassOnALongNumberWithoutTheWordCpf() {
        assertTrue(VoskNumberSearch.looksLikeDocument("anota ai 5299822472"));
    }

    @Test
    void doesNotAskWhenAValidCpfIsAlreadyThere() {
        assertFalse(VoskNumberSearch.looksLikeDocument("meu cpf e 52998224725"));
    }

    @Test
    void doesNotAskForOrdinarySentences() {
        assertFalse(VoskNumberSearch.looksLikeDocument("paguei 237 reais"));
        assertFalse(VoskNumberSearch.looksLikeDocument("me lembra do boleto"));
        assertFalse(VoskNumberSearch.looksLikeDocument(""));
        assertFalse(VoskNumberSearch.looksLikeDocument(null));
    }

    @Test
    void picksTheHypothesisWhereTheCpfAddsUp() {
        var alternatives = alternativesOf(
                "meu cpf e " + SPOKEN_WRONG,
                "meu cpf " + SPOKEN_WRONG,
                "meu cpf e " + SPOKEN_VALID);

        assertEquals(Optional.of("meu cpf e 52998224725"),
                VoskNumberSearch.firstWithValidCpf(alternatives));
    }

    @Test
    void givesUpWhenNoHypothesisAddsUp() {
        var alternatives = alternativesOf("meu cpf e " + SPOKEN_WRONG, "meu cpf " + SPOKEN_WRONG);

        assertTrue(VoskNumberSearch.firstWithValidCpf(alternatives).isEmpty());
    }

    @Test
    void acceptsAnEmptyListOfHypotheses() {
        assertTrue(VoskNumberSearch.firstWithValidCpf(null).isEmpty());
        assertTrue(VoskNumberSearch.firstWithValidCpf(alternativesOf()).isEmpty());
    }
}
