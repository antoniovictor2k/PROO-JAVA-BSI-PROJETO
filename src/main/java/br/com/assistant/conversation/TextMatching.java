package br.com.assistant.conversation;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Utilitários de comparação de texto tolerantes a acento, caixa e erro de transcrição. */
final class TextMatching {

    /** Onze algarismos, aceitando pontos, traços e espaços no meio (ex.: 123.456.789-09). */
    private static final Pattern CPF_LIKE = Pattern.compile("(?<!\\d)\\d(?:[\\s.\\-]*\\d){10}(?!\\d)");

    private TextMatching() {
    }

    /** Minúsculas, sem acento e com um espaço só entre as palavras. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String noAccents = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return noAccents.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
    }

    /** Palavras do texto já normalizado. */
    static List<String> words(String text) {
        String normalized = normalize(text);
        return normalized.isEmpty() ? List.of() : Arrays.asList(normalized.split(" "));
    }

    /** Primeira sequência de onze algarismos do texto, só os dígitos, ou null. */
    static String findElevenDigits(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = CPF_LIKE.matcher(text);
        return matcher.find() ? matcher.group().replaceAll("\\D", "") : null;
    }

    /** Distância de edição (inserções, remoções e trocas) entre duas palavras. */
    static int distance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    /**
     * true se a palavra ouvida pode ser a palavra esperada com erro de transcrição.
     * Palavra curta precisa bater exata; as maiores toleram uma ou duas letras trocadas.
     */
    static boolean sounds(String heard, String expected) {
        if (heard.equals(expected)) {
            return true;
        }
        int length = expected.length();
        if (length <= 4) {
            return false;
        }
        int tolerance = length <= 6 ? 1 : 2;
        return distance(heard, expected) <= tolerance;
    }
}
