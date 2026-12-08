package br.com.assistant.company;

import br.com.assistant.conversation.Bill;
import br.com.assistant.conversation.CompanyUnavailableException;
import br.com.assistant.conversation.MissingDataException;
import br.com.assistant.conversation.Service;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessagingGateway;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanyAgentTest {

    private static final String CPF = "52998224725";
    private static final Duration QUIET = Duration.ofMillis(150);
    private static final Duration FIRST = Duration.ofSeconds(2);

    /** WhatsApp falso: a "empresa" responde cada mensagem conforme o roteiro. */
    private static final class FakeCompany implements MessagingGateway {
        final List<String> received = new CopyOnWriteArrayList<>();
        Function<String, List<String>> script = text -> List.of();
        CompanyBridge bridge;

        @Override
        public void sendText(String to, String text) {
            received.add(text);
            List<String> answers = script.apply(text);
            new Thread(() -> answers.forEach(a -> bridge.onMessage(
                    new IncomingMessage("e" + a.hashCode(), to, to, "", a, false, Instant.now())))).start();
        }

        @Override
        public void sendAudio(String to, AudioAttachment audio) { }
    }

    /** Agente falso que decide pela última fala da empresa e guarda o que viu. */
    private static final class ScriptedBrain implements AgentBrain {
        final List<List<String>> seen = new ArrayList<>();

        @Override
        public AgentDecision decide(String company, Service service, List<String> transcript, Set<String> known) {
            seen.add(transcript);
            String last = transcript.get(transcript.size() - 1).toLowerCase();
            if (last.contains("digite 2")) {
                return reply("2");
            }
            if (last.contains("informe seu cpf")) {
                return reply("{CPF}");
            }
            if (last.contains("instalação")) {
                return known.contains("número da instalação")
                        ? reply("{número da instalação}")
                        : new AgentDecision(AgentDecision.Action.NEED_DATA, "", "número da instalação", "", "", "");
            }
            if (last.contains("valor")) {
                var amount = java.util.regex.Pattern.compile("r\\$ ([\\d.,]*\\d)").matcher(last);
                var due = java.util.regex.Pattern.compile("(\\d{2}/\\d{2}/\\d{4})").matcher(last);
                return new AgentDecision(AgentDecision.Action.DONE, "", "",
                        amount.find() ? amount.group(1) : "", due.find() ? due.group(1) : "", "8360 0000");
            }
            return new AgentDecision(AgentDecision.Action.WAIT, "", "", "", "", "");
        }

        private static AgentDecision reply(String text) {
            return new AgentDecision(AgentDecision.Action.REPLY, text, "", "", "", "");
        }
    }

    private FakeCompany company;
    private ScriptedBrain brain;
    private CompanyAgent agent;

    private void setUp(Function<String, List<String>> script) {
        company = new FakeCompany();
        company.script = script;
        CompanyBridge bridge = new CompanyBridge("Equatorial", "558221269200", company, null, null);
        company.bridge = bridge;
        brain = new ScriptedBrain();
        agent = new CompanyAgent("Equatorial", bridge, brain, QUIET, FIRST);
    }

    @Test
    void walksThroughTheMenuUntilTheBill() {
        setUp(text -> switch (text) {
            case "Olá" -> List.of("Olá, sou a Clara!", "Digite 2 para segunda via");
            case "2" -> List.of("Informe seu CPF");
            case CPF -> List.of("Sua fatura de " + CPF + ": valor R$ 1.234,56, vencimento 10/01/2027");
            default -> List.of();
        });

        Bill bill = agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF));

        assertEquals(List.of("Olá", "2", CPF), company.received);
        assertEquals(new BigDecimal("1234.56"), bill.amount());
        assertEquals(LocalDate.of(2027, 1, 10), bill.dueDate());
        assertEquals("8360 0000", bill.note());
    }

    @Test
    void neverShowsTheCpfToTheAi() {
        setUp(text -> switch (text) {
            case "Olá" -> List.of("Informe seu CPF");
            case CPF -> List.of("CPF 529.982.247-25 confirmado. Seu valor: R$ 10,00");
            default -> List.of();
        });

        agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF));

        for (List<String> transcript : brain.seen) {
            for (String line : transcript) {
                assertFalse(line.contains(CPF) || line.contains("529.982.247-25"), line);
            }
        }
    }

    @Test
    void asksTheClientAndContinuesWhereItStopped() {
        setUp(text -> switch (text) {
            case "Olá" -> List.of("Qual o número da instalação?");
            case "123456" -> List.of("Seu valor é R$ 50,00, vencimento 05/01/2027");
            default -> List.of();
        });

        MissingDataException missing = assertThrows(MissingDataException.class,
                () -> agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF)));
        assertEquals("número da instalação", missing.field());

        Bill bill = agent.fetch("Equatorial", Service.SECOND_COPY,
                Map.of("CPF", CPF, "número da instalação", "123456"));

        assertEquals(List.of("Olá", "123456"), company.received, "não recomeça com outro Olá");
        assertEquals(new BigDecimal("50.00"), bill.amount());
    }

    @Test
    void givesUpWhenTheCompanyIsSilent() {
        setUp(text -> List.of());
        CompanyAgent impatient = new CompanyAgent("Equatorial", company.bridge, brain, QUIET, Duration.ofMillis(300));

        assertThrows(CompanyUnavailableException.class,
                () -> impatient.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF)));
    }

    @Test
    void readsBrazilianAmounts() {
        assertEquals(new BigDecimal("1234.56"), CompanyAgent.parseAmount("R$ 1.234,56"));
        assertEquals(new BigDecimal("87.90"), CompanyAgent.parseAmount("87,90"));
        assertEquals(new BigDecimal("87.90"), CompanyAgent.parseAmount("87.90"));
        assertEquals(new BigDecimal("1234.56"), CompanyAgent.parseAmount("R$ 1.234,56,"));
        assertNull(CompanyAgent.parseAmount("sem valor"));
    }

    @Test
    void masksPersonalDataRepeatedByTheCompany() {
        String masked = CompanyAgent.mask("Instalação 998877 do CPF 529.982.247-25",
                Map.of("número da instalação", "998877"));

        assertEquals("Instalação {número da instalação} do CPF {CPF}", masked);
        assertTrue(CompanyAgent.mask("CPF 52998224725", Map.of()).contains("{CPF}"));
    }
}
