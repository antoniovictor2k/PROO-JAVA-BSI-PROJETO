package br.com.assistant.conversation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FallbackIntentRecognizerTest {

    private record Fixed(String name, Intent intent) implements IntentRecognizer {
        @Override
        public Understanding understand(String text, String context) {
            return new Understanding(intent, null, null, text + " (" + name + ")", name);
        }
    }

    private record Broken() implements IntentRecognizer {
        @Override
        public String name() {
            return "quebrado";
        }

        @Override
        public Understanding understand(String text, String context) {
            throw new IntentRecognitionException("fora do ar");
        }
    }

    @Test
    void keepsTheFirstThatUnderstood() {
        var chain = new FallbackIntentRecognizer(List.of(new Fixed("ia", Intent.DEBTS), new Fixed("local", Intent.GREETING)));

        assertEquals("ia", chain.understand("x", "").source());
    }

    @Test
    void skipsAFailingRecognizer() {
        var chain = new FallbackIntentRecognizer(List.of(new Broken(), new Fixed("local", Intent.CONFIRM)));

        assertEquals(Intent.CONFIRM, chain.understand("sim", "").intent());
    }

    @Test
    void triesTheNextWhenTheFirstDidNotUnderstand() {
        var chain = new FallbackIntentRecognizer(List.of(new Fixed("ia", Intent.UNKNOWN), new Fixed("local", Intent.CANCEL)));

        assertEquals(Intent.CANCEL, chain.understand("cancela", "").intent());
    }

    @Test
    void endsUnknownWhenNobodyUnderstood() {
        var chain = new FallbackIntentRecognizer(List.of(new Fixed("ia", Intent.UNKNOWN), new Broken()));

        Understanding u = chain.understand("blá", "");
        assertEquals(Intent.UNKNOWN, u.intent());
        assertEquals("ia", u.source());
    }
}
