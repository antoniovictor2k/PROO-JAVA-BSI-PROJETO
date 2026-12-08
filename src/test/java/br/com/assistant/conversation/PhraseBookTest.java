package br.com.assistant.conversation;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PhraseBookTest {

    @Test
    void everyMomentHasMoreThanOneVariant() {
        for (Moment moment : Moment.values()) {
            assertTrue(PhraseBook.variants(moment).size() >= 2, moment.name());
        }
    }

    @Test
    void fillsTheFields() {
        assertEquals("Só pra confirmar: é a segunda via da conta da Equatorial? Se for isso mesmo, é só dizer sim.",
                PhraseBook.fill("Só pra confirmar: é a {servico} da {empresa}? Se for isso mesmo, é só dizer sim.",
                        Map.of("servico", "segunda via da conta", "empresa", "Equatorial")));
    }

    @Test
    void dropsAnUnknownNameTogetherWithItsComma() {
        assertEquals("Oi! Que bom te ver de novo.", PhraseBook.fill("Oi, {nome}! Que bom te ver de novo.", Map.of()));
        assertEquals("Qualquer coisa, tô aqui. Tchau!",
                PhraseBook.fill("Qualquer coisa, tô aqui. Tchau, {nome}!", Map.of("nome", "")));
    }

    @Test
    void neverRepeatsTheSameVariantTwiceInARow() {
        PhraseBook book = new PhraseBook(new Random(7));
        String previous = book.say(Moment.FAREWELL, Map.of());
        for (int i = 0; i < 30; i++) {
            String current = book.say(Moment.FAREWELL, Map.of());
            assertNotEquals(previous, current);
            previous = current;
        }
    }

    @Test
    void fixedPhrasesAreTheOnesWithoutChangingData() {
        var fixed = PhraseBook.fixedPhrases();

        assertTrue(fixed.contains("Olá de novo! Pode falar, tô te ouvindo."));
        for (String greeting : PhraseBook.GREETINGS) {
            assertTrue(fixed.contains(greeting + "! Que bom te ver de novo. Em que posso ajudar hoje?"), greeting);
        }
        assertTrue(fixed.stream().noneMatch(p -> p.contains("{")));
        assertTrue(fixed.stream().noneMatch(p -> p.contains("vencimento")), "resultado muda a cada pedido");
    }

    @Test
    void leavesNoBracesBehind() {
        PhraseBook book = new PhraseBook(new Random(3));
        for (Moment moment : Moment.values()) {
            for (int i = 0; i < 5; i++) {
                assertFalse(book.say(moment, Map.of()).contains("{"), moment.name());
            }
        }
    }
}
