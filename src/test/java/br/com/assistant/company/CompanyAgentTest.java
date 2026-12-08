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

        @Override
        public String choose(String company, Service service, String question, List<String> options) {
            return options.stream().filter(o -> o.toLowerCase().contains("fatura")).findFirst().orElse(null);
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
    void answersWithKnownDataInsteadOfAskingAgain() {
        assertEquals("CPF", CompanyAgent.knownKey("CPF do titular", Map.of("CPF", CPF)));
        assertNull(CompanyAgent.knownKey("número da instalação", Map.of("CPF", CPF)));
    }

    @Test
    void picksTheMenuNumberOfTheService() {
        String menu = "Selecione:\n1. Falta de Energia,\n*5.* Segunda via de Fatura,\n6. Alterar Data";
        assertEquals("5", CompanyAgent.menuChoice(menu, Service.SECOND_COPY));
        assertNull(CompanyAgent.menuChoice("Olá! Eu sou a Clara.", Service.SECOND_COPY));
    }

    @Test
    void waitsForTheMenuAfterAGreeting() {
        setUp(text -> switch (text) {
            case "Olá" -> List.of("Olá! Eu sou a Clara.");
            case "5" -> List.of("Seu valor é R$ 20,00, vencimento 05/01/2027");
            default -> List.of();
        });
        // A empresa manda o menu um tempo depois da saudação.
        company.script = text -> {
            if (text.equals("Olá")) {
                new Thread(() -> {
                    company.bridge.onMessage(new IncomingMessage("g", "x", "x", "", "Olá! Eu sou a Clara.", false, Instant.now()));
                    try { Thread.sleep(200); } catch (InterruptedException ignored) { }
                    company.bridge.onMessage(new IncomingMessage("m", "x", "x", "", "Escolha:\n1. Falta de Energia\n5. Segunda via de Fatura", false, Instant.now()));
                }).start();
                return List.of();
            }
            return text.equals("5") ? List.of("Seu valor é R$ 20,00, vencimento 05/01/2027") : List.of();
        };

        Bill bill = agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF));

        assertEquals(List.of("Olá", "5"), company.received, "não responde a saudação com frase");
        assertEquals(new BigDecimal("20.00"), bill.amount());
    }

    @Test
    void usesTheWholeButtonLabel() {
        String heard = "Selecione uma das opções abaixo:\nOpções: [CPF ou CNPJ] [Unidade Consumidora]";
        assertEquals("CPF ou CNPJ", CompanyAgent.optionFor("CPF", heard));
        assertEquals("Unidade Consumidora", CompanyAgent.optionFor("unidade consumidora", heard));
        assertEquals("CPF ou CNPJ", CompanyAgent.optionFor("{CPF}", heard));
        assertNull(CompanyAgent.optionFor("CPF", "Informe seu CPF"));
    }

    @Test
    void continuesAnOpenChatWithoutSayingHelloAgain() {
        setUp(text -> text.equals("5") ? List.of("Seu valor é R$ 30,00, vencimento 05/01/2027") : List.of());
        // A empresa já tinha mandado o menu antes do pedido.
        company.bridge.onMessage(new IncomingMessage("m0", "x", "x", "",
                "Sobre o que você quer falar? Selecione uma opção:\n5. Segunda via de Fatura", false, Instant.now()));

        Bill bill = agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF));

        assertEquals(List.of("5"), company.received);
        assertEquals(new BigDecimal("30.00"), bill.amount());
    }

    @Test
    void startsAgainWhenTheCompanyEndsTheChat() {
        setUp(text -> switch (text) {
            case "Olá" -> company.received.size() == 1
                    ? List.of("Poxa, eu ainda não consigo te ajudar com esse assunto por aqui.")
                    : List.of("Escolha:\n5. Segunda via de Fatura");
            case "5" -> List.of("Seu valor é R$ 40,00, vencimento 05/01/2027");
            default -> List.of();
        });

        Bill bill = agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF));

        assertEquals(List.of("Olá", "Olá", "5"), company.received);
        assertEquals(new BigDecimal("40.00"), bill.amount());
    }

    @Test
    void finishesWhenThereIsNothingToPay() {
        setUp(text -> text.equals("Olá")
                ? List.of("O número de protocolo desse atendimento é 0028573753.",
                        "Oi!\nNão existem contas em aberto para essa unidade consumidora.",
                        "Deu tudo certo? Selecione:\nOpções: [Cadastrar depois] [Cadastrar agora]")
                : List.of());

        Bill bill = agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF));

        assertEquals(0, bill.amount().signum());
        assertEquals("Protocolo: 0028573753", bill.note());
        assertEquals(List.of("Olá"), company.received, "não toca em nenhum botão da oferta");
    }

    @Test
    void letsTheAiPickAnUnknownMenuOption() {
        setUp(text -> switch (text) {
            case "Olá" -> List.of("Qual assunto?\n1. Falta de energia\n2. Minhas faturas");
            case "2" -> List.of("Seu valor é R$ 15,00, vencimento 05/01/2027");
            default -> List.of();
        });

        Bill bill = agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF));

        assertEquals(List.of("Olá", "2"), company.received);
        assertEquals(new BigDecimal("15.00"), bill.amount());
    }

    @Test
    void readsMenusAndButtons() {
        assertEquals(Map.of("1", "Falta de Energia", "5", "Segunda via de Fatura"),
                CompanyAgent.menu("1. Falta de Energia,\n5. Segunda via de Fatura,"));
        assertEquals(List.of("Sim", "Não"), CompanyAgent.buttons("É para esse imóvel?\nOpções: [Sim] [Não]"));
        assertEquals(List.of(), CompanyAgent.buttons("Concorra a prêmios!\nOpções: [👉🏼 Saiba mais]"));
    }

    @Test
    void answersNoToCloseThePreviousSession() {
        setUp(text -> switch (text) {
            case "Olá" -> company.received.size() == 1
                    ? List.of("Posso te ajudar com mais alguma coisa?\nOpções: [Sim] [Não]")
                    : List.of("Escolha:\n5. Segunda via de Fatura");
            case "Não" -> List.of("Quer concorrer a prêmios? Saiba mais",
                    "Antes de encerrar, você pode me contar o que achou da nossa conversa?",
                    "5 - Muito satisfeito\n4 - Satisfeito\n1 - Muito insatisfeito");
            case "5" -> company.received.contains("Não") && company.received.stream().filter("Olá"::equals).count() == 1
                    ? List.of("Obrigada pela avaliação!")
                    : List.of("Seu valor é R$ 25,00, vencimento 05/01/2027");
            default -> List.of();
        });

        Bill bill = agent.fetch("Equatorial", Service.SECOND_COPY, Map.of("CPF", CPF));

        assertEquals(List.of("Olá", "Não", "5", "Olá", "5"), company.received);
        assertEquals(new BigDecimal("25.00"), bill.amount());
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
