package br.com.assistant.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CpfTest {

    /** CPF de teste, com os dígitos verificadores corretos. */
    private static final String VALID = "52998224725";

    @Test
    void acceptsAValidNumber() {
        assertTrue(Cpf.isValid(VALID));
    }

    @Test
    void rejectsWrongCheckDigits() {
        assertFalse(Cpf.isValid("52998224726"));
        assertFalse(Cpf.isValid("12345678910"));
    }

    @Test
    void rejectsRepeatedDigits() {
        // A conta fecha, mas nao e CPF de ninguem.
        assertFalse(Cpf.isValid("11111111111"));
        assertFalse(Cpf.isValid("00000000000"));
    }

    @Test
    void rejectsWhatIsNotElevenDigits() {
        assertFalse(Cpf.isValid("5299822472"));
        assertFalse(Cpf.isValid("529982247250"));
        assertFalse(Cpf.isValid("529.982.247-25"));
        assertFalse(Cpf.isValid(null));
    }

    @Test
    void findsAValidNumberInsideASentence() {
        assertTrue(Cpf.containsValid("meu cpf e " + VALID + " obrigado"));
        assertFalse(Cpf.containsValid("meu cpf e 12345678910"));
        assertFalse(Cpf.containsValid(null));
    }

    @Test
    void doesNotConfuseALongerSequence() {
        // 12 digitos seguidos nao sao um CPF com um digito sobrando.
        assertFalse(Cpf.containsValid("0" + VALID));
        assertFalse(Cpf.containsValid(VALID + "0"));
    }

    @Test
    void punctuatesOnlyValidNumbers() {
        assertEquals("meu cpf e 529.982.247-25",
                Cpf.format("meu cpf e " + VALID));
        assertEquals("o pedido 12345678910 chegou",
                Cpf.format("o pedido 12345678910 chegou"));
    }

    @Test
    void leavesShortNumbersAlone() {
        assertEquals("paguei 237 reais", Cpf.format("paguei 237 reais"));
        assertEquals(null, Cpf.format(null));
    }
}
