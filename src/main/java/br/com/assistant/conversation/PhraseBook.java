package br.com.assistant.conversation;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Roteiro de falas do Tonhão.
 *
 * Cada momento tem algumas variações; a cada vez uma é sorteada, sem repetir a anterior,
 * para a conversa não ficar repetitiva. As frases são curtas e têm vírgula onde a pessoa
 * respiraria, para a voz sintetizada soar mais natural. O que está entre chaves
 * ({nome}, {empresa}, {valor}...) é preenchido na hora.
 */
public class PhraseBook {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)}");

    /** Vírgula e espaço antes de um campo vazio: "Oi, {nome}!" vira "Oi!". */
    private static final Pattern EMPTY_FIELD = Pattern.compile(",?\\s*\\{(\\w+)}");

    private static final Map<Moment, List<String>> PHRASES = new EnumMap<>(Moment.class);

    static {
        PHRASES.put(Moment.INTRODUCTION, List.of(
                "{saudacao}, {nome}! Eu sou o Tonhão, seu assistente. Você me fala o que precisa, e eu resolvo"
                        + " com a empresa pra você. Pode mandar um áudio ou escrever, do jeito que achar melhor.",
                "{saudacao}! Muito prazer, eu sou o Tonhão. Posso pegar sua segunda via, consultar débitos,"
                        + " e muito mais. É só me dizer o que você precisa."));
        PHRASES.put(Moment.GREETING, List.of(
                "{saudacao}, {nome}! Que bom te ver de novo. Em que posso ajudar hoje?",
                "E aí, {nome}! O Tonhão tá aqui. O que vamos resolver agora?",
                "Olá de novo! Pode falar, tô te ouvindo."));
        PHRASES.put(Moment.RECEIVED, List.of(
                "Recebi seu áudio! Só um instante, que eu já tô ouvindo.",
                "Certo, deixa eu entender direitinho o que você pediu.",
                "Opa, chegou aqui! Me dá só um minutinho.",
                "Entendido. Tô processando, já te respondo.",
                "Aguarde só um instante, enquanto eu analiso a sua solicitação."));
        PHRASES.put(Moment.LONG_WAIT, List.of(
                "Ainda tô aqui, viu? Só mais um pouquinho.",
                "Tá demorando um pouco mais que o normal, mas já tô terminando.",
                "Calma, que eu não esqueci de você! Falta pouco."));
        PHRASES.put(Moment.CONFIRMATION, List.of(
                "Deixa eu ver se entendi. Você quer a {servico} da {empresa}, certo? Responde sim ou não.",
                "Só pra confirmar: é a {servico} da {empresa}? Se for isso mesmo, é só dizer sim.",
                "Entendi que você quer a {servico} da {empresa}. Posso seguir?"));
        PHRASES.put(Moment.CONTACTING_COMPANY, List.of(
                "Perfeito! Agora vou falar com a {empresa} pra você. Isso pode levar um minutinho.",
                "Beleza, já tô em contato com a {empresa}. Assim que eles responderem, eu te aviso.",
                "Tô aqui na fila da {empresa}, mas pode deixar que eu espero no seu lugar.",
                "A {empresa} tá respondendo, já tô quase com tudo em mãos."));
        PHRASES.put(Moment.MISSING_DATA, List.of(
                "Pra continuar, preciso do {dado}. Pode me mandar?",
                "Quase lá! Só me fala o {dado}, por favor."));
        PHRASES.put(Moment.SECOND_COPY_RESULT, List.of(
                "Pronto, {nome}! Sua conta da {empresa} é de {valor}, com vencimento no dia {vencimento}."
                        + " Precisa de mais alguma coisa?",
                "Consegui! Aqui está a sua {servico}: {valor}, com vencimento no dia {vencimento}."
                        + " Precisa de mais alguma coisa?"));
        PHRASES.put(Moment.DEBTS_RESULT, List.of(
                "Pronto, {nome}! Você tem {valor} em aberto na {empresa}, com vencimento no dia {vencimento}."
                        + " Precisa de mais alguma coisa?",
                "Consegui! Na {empresa}, o que está em aberto é {valor}, com vencimento no dia {vencimento}."
                        + " Precisa de mais alguma coisa?"));
        PHRASES.put(Moment.NOT_UNDERSTOOD, List.of(
                "Desculpa, não consegui entender direito. Pode repetir, falando um pouquinho mais devagar?",
                "Hmm, acho que o áudio ficou meio baixo. Pode mandar de novo?",
                "Não entendi muito bem. Você pode me dizer de outro jeito? Por exemplo: quero a segunda"
                        + " via da Equatorial."));
        PHRASES.put(Moment.FAILURE, List.of(
                "Poxa, a {empresa} não respondeu agora. Quer que eu tente de novo daqui a pouco?",
                "O sistema da {empresa} parece estar fora do ar. Assim que voltar, eu te aviso, combinado?"));
        PHRASES.put(Moment.CANCELLATION, List.of(
                "Tudo bem, cancelei o pedido. Se precisar, é só me chamar.",
                "Sem problemas, deixei pra lá. Tô por aqui se precisar."));
        PHRASES.put(Moment.FAREWELL, List.of(
                "Foi um prazer te ajudar, {nome}! Até a próxima.",
                "Precisando, é só chamar o Tonhão. Até mais!",
                "Qualquer coisa, tô aqui. Tchau, {nome}!"));
    }

    private final Random random;
    private final Map<Moment, Integer> lastPick = new EnumMap<>(Moment.class);

    public PhraseBook() {
        this(new Random());
    }

    /** Permite fixar o sorteio nos testes. */
    public PhraseBook(Random random) {
        this.random = random;
    }

    /** Todas as variações de um momento, sem preencher. */
    public static List<String> variants(Moment moment) {
        return PHRASES.get(moment);
    }

    /**
     * Falas que saem sempre iguais (sem empresa, valor nem data), já preenchidas como o bot as
     * diria sem saber o nome do contato. São as que valem a pena ter o áudio pronto.
     */
    public static List<String> fixedPhrases() {
        List<String> fixed = new java.util.ArrayList<>();
        for (List<String> options : PHRASES.values()) {
            for (String template : options) {
                String rest = template.replace("{nome}", "").replace("{saudacao}", "");
                if (PLACEHOLDER.matcher(rest).find()) {
                    continue; // tem empresa, valor ou data: muda a cada pedido
                }
                if (template.contains("{saudacao}")) {
                    for (String greeting : GREETINGS) {
                        fixed.add(fill(template, Map.of("saudacao", greeting)));
                    }
                } else {
                    fixed.add(fill(template, Map.of()));
                }
            }
        }
        return fixed;
    }

    /** Saudações conforme o horário: manhã, tarde e noite. */
    public static final List<String> GREETINGS = List.of("Bom dia", "Boa tarde", "Boa noite");

    /** Sorteia uma fala do momento, diferente da última, e preenche os campos. */
    public synchronized String say(Moment moment, Map<String, String> values) {
        List<String> options = PHRASES.get(moment);
        int index = random.nextInt(options.size());
        Integer previous = lastPick.get(moment);
        if (options.size() > 1 && previous != null && previous == index) {
            index = (index + 1) % options.size();
        }
        lastPick.put(moment, index);
        return fill(options.get(index), values);
    }

    /**
     * Troca cada {campo} pelo valor. Campo sem valor some junto com a vírgula da frente,
     * para "Oi, {nome}!" virar "Oi!" quando o nome do contato é desconhecido.
     */
    static String fill(String template, Map<String, String> values) {
        Matcher empty = EMPTY_FIELD.matcher(template);
        StringBuilder withoutEmpty = new StringBuilder();
        while (empty.find()) {
            String value = values.get(empty.group(1));
            boolean missing = value == null || value.isBlank();
            empty.appendReplacement(withoutEmpty, missing ? "" : Matcher.quoteReplacement(empty.group()));
        }
        empty.appendTail(withoutEmpty);

        Matcher field = PLACEHOLDER.matcher(withoutEmpty);
        StringBuilder out = new StringBuilder();
        while (field.find()) {
            field.appendReplacement(out, Matcher.quoteReplacement(values.get(field.group(1)).strip()));
        }
        field.appendTail(out);
        return out.toString();
    }
}
