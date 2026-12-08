package br.com.assistant.conversation;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class KeywordIntentRecognizerTest {

    private final KeywordIntentRecognizer recognizer = new KeywordIntentRecognizer();

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "quero a segunda via da Equatorial | SECOND_COPY",
            "quero a segunda vida da equatorio | SECOND_COPY",
            "me manda o boleto                 | SECOND_COPY",
            "quanto eu to devendo              | DEBTS",
            "tem débito em aberto?             | DEBTS",
            "sim, pode                         | CONFIRM",
            "não pode não                      | DENY",
            "deixa pra lá                      | CANCEL",
            "valeu, tchau                      | GOODBYE",
            "Bom dia!                          | GREETING",
            "meu cpf é 529.982.247-25          | PROVIDE_DATA",
            "o rato roeu a roupa do rei        | UNKNOWN"
    })
    void recognizesTheIntent(String text, Intent expected) {
        assertEquals(expected, recognizer.understand(text, "").intent());
    }

    @Test
    void fixesTheCompanyNameAndReadsTheCpf() {
        Understanding u = recognizer.understand("segunda via da equatorio, cpf 529 982 247 25", "");

        assertEquals("Equatorial", u.company());
        assertEquals("52998224725", u.cpf());
    }

    @Test
    void shortNamesMustMatchExactly() {
        assertNull(recognizer.understand("vida boa", "").company());
        assertEquals("TIM", recognizer.understand("conta da tim", "").company());
    }
}
