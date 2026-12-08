package br.com.assistant.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpokenNumbersTest {

    @Test
    void writesASingleNumberWithDigits() {
        assertEquals("237", SpokenNumbers.toDigits("duzentos e trinta e sete"));
        assertEquals("100", SpokenNumbers.toDigits("cem"));
        assertEquals("15", SpokenNumbers.toDigits("quinze"));
    }

    @Test
    void understandsThousands() {
        assertEquals("o pedido 42790 chegou",
                SpokenNumbers.toDigits("o pedido quarenta e dois mil setecentos e noventa chegou"));
        assertEquals("2023", SpokenNumbers.toDigits("dois mil e vinte e tres"));
    }

    @Test
    void joinsDigitsDictatedOneByOne() {
        assertEquals("meu cpf e 52998224725",
                SpokenNumbers.toDigits("meu cpf e cinco dois nove nove oito dois dois quatro sete dois cinco"));
    }

    @Test
    void joinsNumbersDictatedInBlocks() {
        assertEquals("52998224725", SpokenNumbers.toDigits(
                "quinhentos e vinte e nove novecentos e oitenta e dois duzentos e quarenta e sete vinte e cinco"));
    }

    @Test
    void keepsWordsThatAreRarelyNumbersWhenAlone() {
        // "um" aqui é artigo, não dígito: virar "1 dia" deixaria a frase pior.
        assertEquals("me liga um dia desses", SpokenNumbers.toDigits("me liga um dia desses"));
        assertEquals("espera meia hora", SpokenNumbers.toDigits("espera meia hora"));
    }

    @Test
    void stillUsesThoseWordsInsideASequence() {
        assertEquals("1234", SpokenNumbers.toDigits("um dois tres quatro"));
        assertEquals("96", SpokenNumbers.toDigits("nove meia"));
    }

    @Test
    void doesNotJoinNumbersSeparatedByOtherWords() {
        assertEquals("paguei 237 reais e 50 centavos",
                SpokenNumbers.toDigits("paguei duzentos e trinta e sete reais e cinquenta centavos"));
    }

    @Test
    void readsDosAsTwoOnlyBetweenNumbers() {
        // Confusão conhecida do reconhecedor no meio de uma sequência de dígitos.
        assertEquals("425", SpokenNumbers.toDigits("quatro dos cinco"));
        // Fora dela, "dos" é só preposição.
        assertEquals("o boleto dos meninos", SpokenNumbers.toDigits("o boleto dos meninos"));
    }

    @Test
    void ignoresAccentsAndCase() {
        assertEquals("3", SpokenNumbers.toDigits("Tres"));
        assertEquals("3", SpokenNumbers.toDigits("três"));
    }

    @Test
    void leavesTextWithoutNumbersAlone() {
        String text = "me lembra de pagar o boleto do condominio";
        assertEquals(text, SpokenNumbers.toDigits(text));
        assertFalse(SpokenNumbers.hasNumberWords(text));
    }

    @Test
    void detectsNumberWords() {
        assertTrue(SpokenNumbers.hasNumberWords("sao vinte reais"));
        assertTrue(SpokenNumbers.hasNumberWords("um dia"));
    }

    @Test
    void acceptsNullAndBlank() {
        assertEquals(null, SpokenNumbers.toDigits(null));
        assertEquals("", SpokenNumbers.toDigits(""));
        assertFalse(SpokenNumbers.hasNumberWords(null));
    }
}
