package br.com.assistant.text;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Troca números falados por extenso pelos algarismos correspondentes.
 *
 * O Vosk sempre devolve número por extenso ("cento e vinte e três"), nunca "123".
 * Para CPF, telefone e valores isso atrapalha quem vai ler a transcrição, então o texto
 * passa por aqui antes de virar resposta.
 *
 * <p>Palavras vizinhas que formam um número só viram um grupo ("cento e vinte e três" é
 * 123). Grupos colados viram um número único, que é o que torna um CPF ditado em blocos
 * ("cento e vinte e três, quatrocentos e cinquenta e seis...") legível como 12345678910.
 */
public final class SpokenNumbers {

    /** Valor de cada palavra que nomeia um número. */
    private static final Map<String, Integer> VALUES = new HashMap<>();

    /** Liga partes de um mesmo número: "cento <e> vinte". */
    private static final String CONNECTOR = "e";

    /**
     * "dos" é confundido com "dois" no meio de uma sequência de dígitos: o reconhecedor
     * prefere a palavra comum. Só vale quando está cercada por números dos dois lados.
     */
    private static final String CONFUSED_WITH_TWO = "dos";

    /**
     * Sozinhas, estas palavras quase nunca são número: "me liga <um> dia", "<meia> hora".
     * Em sequência com outras ("um dois três") continuam valendo como dígito.
     */
    private static final List<String> AMBIGUOUS_ALONE = List.of("um", "uma", "meia");

    static {
        VALUES.put("zero", 0);
        VALUES.put("um", 1);
        VALUES.put("uma", 1);
        VALUES.put("dois", 2);
        VALUES.put("duas", 2);
        VALUES.put("tres", 3);
        VALUES.put("quatro", 4);
        VALUES.put("cinco", 5);
        VALUES.put("seis", 6);
        VALUES.put("meia", 6);
        VALUES.put("sete", 7);
        VALUES.put("oito", 8);
        VALUES.put("nove", 9);
        VALUES.put("dez", 10);
        VALUES.put("onze", 11);
        VALUES.put("doze", 12);
        VALUES.put("treze", 13);
        VALUES.put("catorze", 14);
        VALUES.put("quatorze", 14);
        VALUES.put("quinze", 15);
        VALUES.put("dezesseis", 16);
        VALUES.put("dezessete", 17);
        VALUES.put("dezoito", 18);
        VALUES.put("dezenove", 19);
        VALUES.put("vinte", 20);
        VALUES.put("trinta", 30);
        VALUES.put("quarenta", 40);
        VALUES.put("cinquenta", 50);
        VALUES.put("sessenta", 60);
        VALUES.put("setenta", 70);
        VALUES.put("oitenta", 80);
        VALUES.put("noventa", 90);
        VALUES.put("cem", 100);
        VALUES.put("cento", 100);
        VALUES.put("duzentos", 200);
        VALUES.put("trezentos", 300);
        VALUES.put("quatrocentos", 400);
        VALUES.put("quinhentos", 500);
        VALUES.put("seiscentos", 600);
        VALUES.put("setecentos", 700);
        VALUES.put("oitocentos", 800);
        VALUES.put("novecentos", 900);
        VALUES.put("mil", 1_000);
    }

    private SpokenNumbers() {
    }

    /** Escreve com algarismos todo número que aparecer por extenso em {@code text}. */
    public static String toDigits(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        String[] tokens = text.strip().split("\\s+");
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < tokens.length) {
            int end = runEndsAt(tokens, i);
            if (end == i) {
                append(out, tokens[i]);
                i++;
                continue;
            }
            append(out, digitsOf(tokens, i, end));
            i = end;
        }
        return out.toString();
    }

    /** True se houver pelo menos uma palavra de número, mesmo ambígua. */
    public static boolean hasNumberWords(String text) {
        if (text == null) {
            return false;
        }
        for (String token : text.strip().split("\\s+")) {
            if (VALUES.containsKey(key(token))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Onde termina a sequência de palavras de número que começa em {@code start}.
     *
     * @return o índice logo depois da sequência, ou o próprio {@code start} quando não há
     *         número ali ou quando é uma palavra ambígua sozinha
     */
    private static int runEndsAt(String[] tokens, int start) {
        if (!VALUES.containsKey(key(tokens[start]))) {
            return start;
        }
        int end = start + 1;
        while (end < tokens.length) {
            String token = key(tokens[end]);
            if (VALUES.containsKey(token)) {
                end++;
            } else if (continuesRun(tokens, end)) {
                end++;
            } else {
                break;
            }
        }
        // Palavra ambígua sozinha ("um dia") fica como está.
        if (end - start == 1 && AMBIGUOUS_ALONE.contains(key(tokens[start]))) {
            return start;
        }
        return end;
    }

    /** True para as palavras que ligam dois números em vez de encerrar a sequência. */
    private static boolean continuesRun(String[] tokens, int index) {
        String token = key(tokens[index]);
        boolean bridge = CONNECTOR.equals(token) || CONFUSED_WITH_TWO.equals(token);
        return bridge && index + 1 < tokens.length && VALUES.containsKey(key(tokens[index + 1]));
    }

    /** Converte a sequência {@code [start, end)} no número que ela representa. */
    private static String digitsOf(String[] tokens, int start, int end) {
        List<Long> groups = new ArrayList<>();
        long current = 0;
        int lastScale = -1;
        boolean open = false;
        for (int i = start; i < end; i++) {
            String token = key(tokens[i]);
            if (CONNECTOR.equals(token)) {
                continue;
            }
            int value = CONFUSED_WITH_TWO.equals(token) ? 2 : VALUES.get(token);
            if (value == 1_000) {
                current = (current == 0 ? 1 : current) * 1_000;
                lastScale = scaleOf(value);
                open = true;
                continue;
            }
            int scale = scaleOf(value);
            // Em português a ordem cai: centena, dezena, unidade. Se não caiu, começou
            // outro número ("quatrocentos" logo depois de "três").
            if (open && scale >= lastScale) {
                groups.add(current);
                current = 0;
            }
            current += value;
            lastScale = scale;
            open = true;
        }
        if (open) {
            groups.add(current);
        }
        StringBuilder digits = new StringBuilder();
        for (Long group : groups) {
            digits.append(group);
        }
        return digits.toString();
    }

    /** Ordem de grandeza da palavra: unidade, dezena, centena ou milhar. */
    private static int scaleOf(int value) {
        if (value >= 1_000) {
            return 3;
        }
        if (value >= 100) {
            return 2;
        }
        return value >= 20 ? 1 : 0;
    }

    private static void append(StringBuilder out, String word) {
        if (!out.isEmpty()) {
            out.append(' ');
        }
        out.append(word);
    }

    /** Forma usada na busca: sem acento e em minúsculas, pois "três" e "tres" coexistem. */
    private static String key(String token) {
        String lower = token.toLowerCase(Locale.ROOT);
        String flat = Normalizer.normalize(lower, Normalizer.Form.NFD);
        return flat.replaceAll("\\p{M}", "");
    }
}
