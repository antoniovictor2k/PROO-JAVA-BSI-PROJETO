package br.com.assistant.conversation;

import br.com.assistant.conversation.Conversation.Stage;
import br.com.assistant.text.Cpf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Duration;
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
    /** Avisos enviados na hora ao cliente enquanto a empresa responde; null não avisa. */
    private volatile java.util.function.BiConsumer<String, String> progress;
    /** De quanto em quanto tempo avisar que ainda está esperando a empresa. */
    private Duration longWait = Duration.ofSeconds(20);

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
            Answer answer = next(contact, conversation, understood, name == null ? "" : name, text);
            if (firstContact && understood.intent().isRequest()) {
                // Já chegou pedindo: se apresenta numa frase e segue com o pedido.
                answer = answer.prefixed(greeting() + "! Eu sou o Tonhão, seu assistente.");
            }
            conversation.markIntroduced();
            return answer;
        }
    }

    /**
     * Recebe os avisos de andamento ("tô falando com a Equatorial", "ainda tô aqui"),
     * enviados na hora, enquanto a resposta final não sai.
     */
    public void onProgress(java.util.function.BiConsumer<String, String> listener) {
        this.progress = listener;
    }

    /** Permite encurtar o intervalo dos avisos de espera nos testes. */
    void longWaitEvery(Duration interval) {
        this.longWait = interval;
    }

    /** Bom dia até 11:59, boa tarde até 17:59 e boa noite a partir das 18h, pelo relógio da máquina. */
    String greeting() {
        int hour = LocalTime.now(clock).getHour();
        if (hour < 12) {
            return "Bom dia";
        }
        return hour < 18 ? "Boa tarde" : "Boa noite";
    }

    /** Pedido para outra pessoa ou outra conta: os dados do cliente anterior não servem. */
    private static final java.util.regex.Pattern ANOTHER_HOLDER = java.util.regex.Pattern.compile(
            "outr[oa]s? (cpf|titular|pessoa|conta|cliente|unidade|im[oó]vel|instala[cç][aã]o|casa)"
                    + "|nov[oa] (cpf|titular|conta|cliente)|(trocar|mudar|alterar) (o |de )?cpf|cpf diferente",
            java.util.regex.Pattern.CASE_INSENSITIVE);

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
    private Answer next(String contact, Conversation c, Understanding u, String name, String text) {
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
        if (ANOTHER_HOLDER.matcher(text).find() || ANOTHER_HOLDER.matcher(u.corrected()).find()) {
            // "Outro CPF", "outra conta", "novo titular": esquece os dados do cliente anterior.
            log.info("Pedido para outro titular: esquecendo o CPF e os dados anteriores");
            c.forgetCustomer();
            if (!u.intent().isRequest() && u.cpf() == null) {
                c.reset();
                String fresh = "Claro! Vamos começar do zero para o outro titular. 🔄\n\n"
                        + "Me diz o que você precisa: *segunda via da conta* ou *consulta de débitos*, e de qual empresa.";
                return new Answer(fresh, "Claro! Vamos começar do zero para o outro titular. "
                        + "Me diz o que você precisa: segunda via da conta ou consulta de débitos, e de qual empresa.");
            }
        }
        if (c.stage() == Stage.AWAITING_COMPANY_DATA) {
            // A empresa pediu um dado: o que o cliente mandou é a resposta, do jeito que veio.
            c.answer(text.strip());
            return contactCompany(contact, c, values);
        }
        if (u.intent().isRequest() && c.stage() == Stage.AWAITING_CONFIRMATION
                && Service.of(u.intent()) == c.service()
                && (u.company() == null || u.company().equals(c.company()))) {
            // "Isso, a segunda via da Equatorial": repetir o pedido é confirmar.
            return awaitingConfirmation(contact, c, new Understanding(Intent.CONFIRM, u.company(), u.cpf(),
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
            case AWAITING_CONFIRMATION -> awaitingConfirmation(contact, c, u, values);
            case AWAITING_CPF -> awaitingCpf(contact, c, u, values);
            case AWAITING_COMPANY_DATA -> contactCompany(contact, c, values);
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

    private Answer awaitingConfirmation(String contact, Conversation c, Understanding u, Map<String, String> values) {
        if (u.intent() == Intent.CONFIRM) {
            if (u.cpf() != null) {
                c.setCpf(u.cpf());
            }
            return c.cpf() != null && Cpf.isValid(c.cpf())
                    ? contactCompany(contact, c, values)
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

    private Answer awaitingCpf(String contact, Conversation c, Understanding u, Map<String, String> values) {
        if (u.cpf() == null) {
            return askFor(c, Stage.AWAITING_CPF, "seu CPF", values);
        }
        if (!Cpf.isValid(u.cpf())) {
            return new Answer(
                    "Hmm, esse *CPF* não fechou a conta. Pode conferir os números e mandar de novo?",
                    "Hmm, esse CPF não fechou a conta. Pode conferir os números e mandar de novo?");
        }
        c.setCpf(u.cpf());
        return contactCompany(contact, c, values);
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
     * Com quem acompanhe o andamento ({@link #onProgress}), o aviso "tô falando com a
     * empresa" sai na hora e, a cada {@code longWait}, um "ainda tô aqui": a empresa de
     * verdade pode levar mais de um minuto. Por escrito vai o resultado com o resumo em
     * tópicos; no áudio, só a frase.
     */
    private Answer contactCompany(String contact, Conversation c, Map<String, String> values) {
        values.put("empresa", bold(c.company()));
        values.put("servico", bold(c.service().spoken()));
        String contacting = phrases.say(Moment.CONTACTING_COMPANY, values);
        java.util.function.BiConsumer<String, String> listener = progress;
        if (listener != null) {
            notify(listener, contact, contacting);
        }
        boolean keep = false;
        try {
            Bill bill = fetchWithUpdates(contact, c, listener);
            Answer result = result(c, bill, values);
            return listener != null ? result : result.prefixed(contacting);
        } catch (MissingDataException e) {
            // A empresa pediu algo que o cliente não deu: pergunta e continua quando ele responder.
            keep = true;
            c.askedFor(e.field());
            values.put("dado", bold(e.field()));
            values.put("empresa", bold(c.company()));
            return Answer.of("A " + bold(c.company()) + " pediu mais um dado. " + phrases.say(Moment.MISSING_DATA, values));
        } catch (CompanyUnavailableException e) {
            log.warn("A empresa {} não respondeu: {}", c.company(), e.getMessage());
            String failure = phrases.say(Moment.FAILURE, values);
            return new Answer("⚠️ " + failure + "\n\n_Motivo: " + e.getMessage() + "_",
                    listener != null ? failure : contacting + " " + failure);
        } finally {
            if (!keep) {
                c.reset();
            }
        }
    }

    /** Busca a conta e, enquanto ela não chega, avisa de tempos em tempos que segue esperando. */
    private Bill fetchWithUpdates(String contact, Conversation c, java.util.function.BiConsumer<String, String> listener) {
        Map<String, String> data = c.companyData();
        if (listener == null) {
            return companies.fetch(c.company(), c.service(), data);
        }
        java.util.concurrent.CompletableFuture<Bill> pending =
                java.util.concurrent.CompletableFuture.supplyAsync(() -> companies.fetch(c.company(), c.service(), data));
        while (true) {
            try {
                return pending.get(longWait.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                notify(listener, contact, phrases.say(Moment.LONG_WAIT, Map.of()));
            } catch (java.util.concurrent.ExecutionException e) {
                if (e.getCause() instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new CompanyUnavailableException(String.valueOf(e.getCause()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CompanyUnavailableException("espera interrompida");
            }
        }
    }

    private static void notify(java.util.function.BiConsumer<String, String> listener, String contact, String text) {
        try {
            listener.accept(contact, text);
        } catch (RuntimeException e) {
            log.debug("Não consegui mandar o aviso de andamento: {}", e.getMessage());
        }
    }

    private Answer result(Conversation c, Bill bill, Map<String, String> values) {
        if (bill.amount().signum() == 0) {
            String none = "✅ Boa notícia! Não encontrei contas em aberto na " + bold(bill.company()) + ".";
            String protocol = bill.note() == null || bill.note().isBlank() ? ""
                    : "\n▸ " + bill.note().strip();
            return new Answer(none + protocol + "\n\nPrecisa de mais alguma coisa?",
                    "Boa notícia! Não encontrei contas em aberto na " + bill.company() + ". Precisa de mais alguma coisa?");
        }
        boolean hasDue = bill.dueDate() != null;
        values.put("valor", bold(money(bill.amount())));
        values.put("vencimento", bold(hasDue ? bill.dueDate().format(DUE_DATE) : "informado pela empresa"));
        Moment moment = c.service() == Service.DEBTS ? Moment.DEBTS_RESULT : Moment.SECOND_COPY_RESULT;
        String phrase = phrases.say(moment, values);
        StringBuilder card = new StringBuilder()
                .append(c.service().icon()).append(" *").append(c.service().title()).append("*\n")
                .append("▸ Empresa: *").append(bill.company()).append("*\n")
                .append("▸ Valor: *").append(money(bill.amount())).append("*");
        if (hasDue) {
            card.append("\n▸ Vencimento: *").append(bill.dueDate().format(CARD_DATE)).append("*");
        }
        if (bill.note() != null && !bill.note().isBlank()) {
            card.append("\n▸ Código: `").append(bill.note().strip()).append("`");
        }
        return new Answer(phrase + "\n\n" + card, phrase);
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
