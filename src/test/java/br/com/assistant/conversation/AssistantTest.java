package br.com.assistant.conversation;

import br.com.assistant.conversation.Conversation.Stage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Roteiro completo do Tonhão, com as palavras-chave e a empresa simulada. */
class AssistantTest {

    private static final String CONTACT = "5598999999999";
    /** CPF de exemplo com dígitos verificadores válidos. */
    private static final String VALID_CPF = "529.982.247-25";

    private Assistant assistant;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-08T12:00:00Z"), ZoneId.of("America/Sao_Paulo"));
        assistant = new Assistant(new KeywordIntentRecognizer(), new SimulatedCompanyService(clock),
                new PhraseBook(new Random(42)), clock);
    }

    private String say(String text) {
        return assistant.reply(CONTACT, "Antonio", text).written();
    }

    private Stage stage() {
        return assistant.conversationWith(CONTACT).stage();
    }

    @Test
    void introducesItselfOnTheFirstGreetingAndGreetsBackLater() {
        String first = say("oi");
        assertTrue(first.contains("Tonhão"), first);

        String second = say("bom dia");
        assertTrue(PhraseBook.variants(Moment.GREETING).stream()
                .map(v -> PhraseBook.fill(v, java.util.Map.of("nome", "Antonio", "saudacao", "Bom dia")))
                .anyMatch(second::equals), second);
    }

    @Test
    void runsTheWholeSecondCopyScript() {
        say("oi");

        String confirm = say("quero a segunda vida da equatorio");
        assertEquals(Stage.AWAITING_CONFIRMATION, stage());
        assertTrue(confirm.contains("*segunda via da conta* da *Equatorial*"), confirm);

        String askCpf = say("sim");
        assertEquals(Stage.AWAITING_CPF, stage());
        assertTrue(askCpf.contains("seu CPF"), askCpf);

        String result = say("meu cpf é " + VALID_CPF);
        assertEquals(Stage.IDLE, stage());
        assertTrue(result.contains("Equatorial"), result);
        assertTrue(result.contains("R$ "), result);
        assertTrue(result.contains(" de dezembro") || result.contains(" de janeiro"), result);
    }

    @Test
    void introducesItselfAndFollowsWhenTheFirstMessageIsARequest() {
        String answer = say("oi tonhão, quero a segunda via da Equatorial");

        assertTrue(answer.startsWith("Bom dia! Eu sou o Tonhão"), answer); // 12h UTC = 9h em São Paulo
        assertEquals(Stage.AWAITING_CONFIRMATION, stage());
    }

    @ParameterizedTest
    @CsvSource({"00:00, Bom dia", "11:59, Bom dia", "12:00, Boa tarde", "17:59, Boa tarde",
            "18:00, Boa noite", "23:59, Boa noite"})
    void greetsAccordingToTheTimeOfDay(String time, String expected) {
        ZoneId zone = ZoneId.of("America/Sao_Paulo");
        Instant at = java.time.LocalDate.of(2026, 12, 8).atTime(java.time.LocalTime.parse(time))
                .atZone(zone).toInstant();
        Assistant atTime = new Assistant(new KeywordIntentRecognizer(),
                new SimulatedCompanyService(), new PhraseBook(), Clock.fixed(at, zone));

        assertEquals(expected, atTime.greeting());
    }

    @Test
    void highlightsTheDataInBold() {
        say("segunda via da Equatorial");
        say("sim");
        String result = say(VALID_CPF);

        assertTrue(result.contains("*Equatorial*"), result);
        assertTrue(result.matches("(?s).*\\*R\\$ [0-9.]+,\\d{2}\\*.*"), result);
    }

    @Test
    void writesASummaryButSpeaksOnlyThePhrase() {
        Answer confirm = assistant.reply(CONTACT, "", "segunda via da Equatorial");
        assertTrue(confirm.written().contains("📋 *Resumo do pedido*"), confirm.written());
        assertTrue(confirm.written().contains("▸ Empresa: *Equatorial*"), confirm.written());
        assertFalse(confirm.spoken().contains("▸"), confirm.spoken());

        assistant.reply(CONTACT, "", "sim");
        Answer result = assistant.reply(CONTACT, "", VALID_CPF);
        assertTrue(result.written().contains("▸ Vencimento: *"), result.written());
        assertFalse(result.spoken().contains("▸"), result.spoken());
        assertTrue(result.spoken().contains("Equatorial"), result.spoken());
    }

    @Test
    void greetsWithTheTimeOfDayInTheScript() {
        String first = say("oi");

        assertTrue(first.startsWith("Bom dia"), first); // 12h UTC = 9h em São Paulo
    }

    @Test
    void asksTheCpfAgainForAnotherHolder() {
        say("segunda via da Equatorial");
        say("sim");
        say(VALID_CPF);

        say("quero a segunda via de outra conta da Equatorial");
        String answer = say("sim");

        assertEquals(Stage.AWAITING_CPF, stage());
        assertTrue(answer.contains("CPF"), answer);
    }

    @Test
    void startsOverWhenAskedForANewCpf() {
        say("segunda via da Equatorial");
        say("sim");
        say(VALID_CPF);

        String answer = say("quero iniciar uma nova conversa para outro CPF");

        assertEquals(Stage.IDLE, stage());
        assertTrue(answer.contains("outro titular"), answer);
        assertNull(assistant.conversationWith(CONTACT).cpf());
    }

    @Test
    void remembersTheCpfForTheNextRequest() {
        say("segunda via da Equatorial");
        say("sim");
        say(VALID_CPF);

        say("quanto eu to devendo na clara");
        String result = say("pode");

        assertEquals(Stage.IDLE, stage());
        assertTrue(result.contains("Claro"), result);
        assertTrue(result.contains("em aberto"), result);
    }

    @Test
    void asksForTheCompanyWhenItIsMissing() {
        String ask = say("quero minha segunda via");
        assertEquals(Stage.AWAITING_COMPANY, stage());
        assertTrue(ask.contains("nome da empresa"), ask);

        String confirm = say("da Vivo");
        assertEquals(Stage.AWAITING_CONFIRMATION, stage());
        assertTrue(confirm.contains("Vivo"), confirm);
    }

    @Test
    void cancelsAtAnyPoint() {
        say("segunda via da Equatorial");
        String answer = say("deixa pra lá");

        assertEquals(Stage.IDLE, stage());
        assertTrue(PhraseBook.variants(Moment.CANCELLATION).contains(answer), answer);
    }

    @Test
    void sayingNoDropsTheRequest() {
        say("segunda via da Equatorial");
        say("não");

        assertEquals(Stage.IDLE, stage());
    }

    @Test
    void rejectsAnInvalidCpf() {
        say("segunda via da Equatorial");
        say("sim");
        String answer = say("12345678900");

        assertEquals(Stage.AWAITING_CPF, stage());
        assertTrue(answer.contains("CPF"), answer);
    }

    @Test
    void saysItDidNotUnderstandNonsense() {
        say("oi");
        String answer = say("o rato roeu a roupa do rei");

        assertTrue(PhraseBook.variants(Moment.NOT_UNDERSTOOD).contains(answer), answer);
    }

    @Test
    void reportsWhenTheCompanyIsDown() {
        Assistant failing = new Assistant(new KeywordIntentRecognizer(),
                (company, service, cpf) -> { throw new CompanyUnavailableException("fora do ar"); },
                new PhraseBook(new Random(1)));
        failing.reply(CONTACT, "", "segunda via da Equatorial");
        failing.reply(CONTACT, "", "sim");
        String answer = failing.reply(CONTACT, "", VALID_CPF).written();

        assertTrue(answer.contains("Equatorial"), answer);
        assertFalse(answer.contains("R$"), answer);
    }

    @Test
    void formatsMoneyWithAPlainSpace() {
        assertEquals("R$ 187,45", Assistant.money(new java.math.BigDecimal("187.45")));
    }
}
