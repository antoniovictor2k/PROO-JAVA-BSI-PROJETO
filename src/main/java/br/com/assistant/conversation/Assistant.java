package br.com.assistant.conversation;

import br.com.assistant.conversation.Conversation.Stage;
import br.com.assistant.text.Cpf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * O Tonhão: conduz a conversa com cada contato seguindo o roteiro.
 *
 * Fluxo de um pedido: entende o que a pessoa quer, pergunta a empresa se faltar, confirma,
 * pede o CPF se ainda não tiver, fala com a empresa e devolve o resultado. A qualquer
 * momento a pessoa pode cancelar ou se despedir.
 */
public class Assistant {

    private static final Logger log = LoggerFactory.getLogger(Assistant.class);

    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private static final DateTimeFormatter DUE_DATE = DateTimeFormatter.ofPattern("d 'de' MMMM", PT_BR);
    private static final DateTimeFormatter CARD_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy", PT_BR);

    private final IntentRecognizer recognizer;
    private final CompanyService companies;
    private final PhraseBook phrases;
    private final Map<String, Conversation> conversations = new ConcurrentHashMap<>();
    private final Clock clock;

    public Assistant(IntentRecognizer recognizer, CompanyService companies, PhraseBook phrases) {
        this(recognizer, companies, phrases, Clock.systemDefaultZone());
    }

    /** Permite fixar o horário nos testes (ele decide entre bom dia, boa tarde e boa noite). */
    public Assistant(IntentRecognizer recognizer, CompanyService companies, PhraseBook phrases, Clock clock) {
        this.recognizer = recognizer;
        this.companies = companies;
        this.phrases = phrases;
        this.clock = clock;
    }

    /**
     * Resposta do Tonhão para a mensagem.
     *
     * @param contact identificador da conversa (o número do contato)
     * @param name    nome do contato; vazio quando não se sabe
     * @param text    mensagem escrita ou transcrita
     */
    public Answer reply(String contact, String name, String text) {
        Conversation conversation = conversations.computeIfAbsent(contact, c -> new Conversation());
        synchronized (conversation) {
            Understanding understood = understand(text, conversation);
            boolean firstContact = !conversation.introduced();
            Answer answer = next(conversation, understood, name == null ? "" : name);
            if (firstContact && understood.intent().isRequest()) {
                // Já chegou pedindo: se apresenta numa frase e segue com o pedido.
                answer = answer.prefixed(greeting() + "! Eu sou o Tonhão, seu assistente.");
            }
            conversation.markIntroduced();
            return answer;
        }
    }

    /** Bom dia até 11:59, boa tarde até 17:59 e boa noite a partir das 18h, pelo relógio da máquina. */
    String greeting() {
        int hour = LocalTime.now(clock).getHour();
        if (hour < 12) {
            return "Bom dia";
        }
        return hour < 18 ? "Boa tarde" : "Boa noite";
    }

    /** Estado atual da conversa com o contato (usado nos testes). */
    Conversation conversationWith(String contact) {
        return conversations.computeIfAbsent(contact, c -> new Conversation());
    }

    /** Pergunta à IA e completa o que ela deixou de fora com a leitura local do texto. */
    private Understanding understand(String text, Conversation conversation) {
        Understanding u = recognizer.understand(text, conversation.describeForAi());
        String company = u.company() != null ? u.company() : Companies.findIn(text).orElse(null);
        String cpf = u.cpf() != null ? u.cpf() : TextMatching.findElevenDigits(text);
        log.info("Entendi ({}): intenção={} empresa={} cpf={} frase=\"{}\"", u.source(), u.intent(),
                company, cpf == null ? "-" : "informado", u.corrected());
        return new Understanding(u.intent(), company, cpf, u.corrected(), u.source());
    }

    /** Próxima fala, conforme o ponto da conversa (máquina de estados). */
    private Answer next(Conversation c, Understanding u, String name) {
        Map<String, String> values = new HashMap<>();
        values.put("nome", name);
        values.put("saudacao", greeting());

        // Valem em qualquer ponto da conversa.
        if (u.intent() == Intent.CANCEL) {
            c.reset();
            return say(Moment.CANCELLATION, values);
        }
        if (u.intent() == Intent.GOODBYE) {
            c.reset();
            return say(Moment.FAREWELL, values);
        }
        if (u.intent().isRequest() && c.stage() == Stage.AWAITING_CONFIRMATION
                && Service.of(u.intent()) == c.service()
                && (u.company() == null || u.company().equals(c.company()))) {
            // "Isso, a segunda via da Equatorial": repetir o pedido é confirmar.
            return awaitingConfirmation(c, new Understanding(Intent.CONFIRM, u.company(), u.cpf(),
                    u.corrected(), u.source()), values);
        }
        if (u.intent().isRequest()) {
            // Pedido novo, mesmo no meio de outro: vale o último que a pessoa fez.
            c.request(Service.of(u.intent()), u.company());
            return askCompanyOrConfirm(c, values);
        }

        return switch (c.stage()) {
            case IDLE -> idle(c, u, values);
            case AWAITING_COMPANY -> awaitingCompany(c, u, values);
            case AWAITING_CONFIRMATION -> awaitingConfirmation(c, u, values);
            case AWAITING_CPF -> awaitingCpf(c, u, values);
        };
    }

    private Answer say(Moment moment, Map<String, String> values) {
        return Answer.of(phrases.say(moment, values));
    }

    private Answer idle(Conversation c, Understanding u, Map<String, String> values) {
        if (u.intent() == Intent.GREETING) {
            return say(c.introduced() ? Moment.GREETING : Moment.INTRODUCTION, values);
        }
        if (!c.introduced()) {
            return say(Moment.INTRODUCTION, values);
        }
        return say(Moment.NOT_UNDERSTOOD, values);
    }

    private Answer awaitingCompany(Conversation c, Understanding u, Map<String, String> values) {
        if (u.company() != null) {
            c.setCompany(u.company());
            return askCompanyOrConfirm(c, values);
        }
        return askFor(c, Stage.AWAITING_COMPANY, "nome da empresa", values);
    }

    private Answer awaitingConfirmation(Conversation c, Understanding u, Map<String, String> values) {
        if (u.intent() == Intent.CONFIRM) {
            if (u.cpf() != null) {
                c.setCpf(u.cpf());
            }
            return c.cpf() != null && Cpf.isValid(c.cpf())
                    ? contactCompany(c, values)
                    : askFor(c, Stage.AWAITING_CPF, "seu CPF", values);
        }
        if (u.intent() == Intent.DENY) {
            c.reset();
            return say(Moment.CANCELLATION, values);
        }
        if (u.company() != null && !u.company().equals(c.company())) {
            // "Não, é da Claro": troca a empresa e confirma de novo.
            c.setCompany(u.company());
            return askCompanyOrConfirm(c, values);
        }
        return confirmation(c, values).prefixed(phrases.say(Moment.NOT_UNDERSTOOD, values));
    }

    private Answer awaitingCpf(Conversation c, Understanding u, Map<String, String> values) {
        if (u.cpf() == null) {
            return askFor(c, Stage.AWAITING_CPF, "seu CPF", values);
        }
        if (!Cpf.isValid(u.cpf())) {
            return new Answer(
                    "Hmm, esse *CPF* não fechou a conta. Pode conferir os números e mandar de novo?",
                    "Hmm, esse CPF não fechou a conta. Pode conferir os números e mandar de novo?");
        }
        c.setCpf(u.cpf());
        return contactCompany(c, values);
    }

    /** Com a empresa, confirma o pedido; sem ela, pergunta qual é. */
    private Answer askCompanyOrConfirm(Conversation c, Map<String, String> values) {
        if (c.company() == null) {
            return askFor(c, Stage.AWAITING_COMPANY, "nome da empresa", values);
        }
        c.moveTo(Stage.AWAITING_CONFIRMATION);
        return confirmation(c, values);
    }

    /** Frase de confirmação e, por escrito, o resumo do pedido. */
    private Answer confirmation(Conversation c, Map<String, String> values) {
        values.put("servico", bold(c.service().spoken()));
        values.put("empresa", bold(c.company()));
        String phrase = phrases.say(Moment.CONFIRMATION, values);
        String card = "📋 *Resumo do pedido*\n"
                + "▸ Serviço: *" + c.service().title() + "*\n"
                + "▸ Empresa: *" + c.company() + "*";
        return new Answer(phrase + "\n\n" + card + "\n\nResponda *sim* ou *não*.", phrase);
    }

    private Answer askFor(Conversation c, Stage stage, String data, Map<String, String> values) {
        c.moveTo(stage);
        values.put("dado", bold(data));
        return say(Moment.MISSING_DATA, values);
    }

    /**
     * Fala com a empresa e devolve o resultado.
     *
     * Por escrito vai a frase do resultado e um resumo em tópicos; no áudio, o aviso de
     * contato com a empresa seguido da frase do resultado.
     */
    private Answer contactCompany(Conversation c, Map<String, String> values) {
        values.put("empresa", bold(c.company()));
        values.put("servico", bold(c.service().spoken()));
        String contacting = phrases.say(Moment.CONTACTING_COMPANY, values);
        try {
            Bill bill = companies.fetch(c.company(), c.service(), c.cpf());
            values.put("valor", bold(money(bill.amount())));
            values.put("vencimento", bold(bill.dueDate().format(DUE_DATE)));
            Moment moment = c.service() == Service.DEBTS ? Moment.DEBTS_RESULT : Moment.SECOND_COPY_RESULT;
            String result = phrases.say(moment, values);
            String card = c.service().icon() + " *" + c.service().title() + "*\n"
                    + "▸ Empresa: *" + bill.company() + "*\n"
                    + "▸ Valor: *" + money(bill.amount()) + "*\n"
                    + "▸ Vencimento: *" + bill.dueDate().format(CARD_DATE) + "*";
            return new Answer(result + "\n\n" + card, contacting + " " + result);
        } catch (CompanyUnavailableException e) {
            log.warn("A empresa {} não respondeu: {}", c.company(), e.getMessage());
            String failure = phrases.say(Moment.FAILURE, values);
            return new Answer("⚠️ " + failure, contacting + " " + failure);
        } finally {
            c.reset();
        }
    }

    /** Negrito do WhatsApp; a voz ignora os asteriscos. */
    private static String bold(String value) {
        return value == null || value.isBlank() ? value : "*" + value.strip() + "*";
    }

    /** R$ 187,45, com espaço comum (o formatador põe um espaço especial que a voz estranha). */
    static String money(BigDecimal amount) {
        return NumberFormat.getCurrencyInstance(PT_BR).format(amount).replace(' ', ' ');
    }
}
