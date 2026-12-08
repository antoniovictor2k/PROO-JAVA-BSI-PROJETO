package br.com.assistant.text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reconhece e formata CPF dentro de um texto.
 *
 * Os dois últimos algarismos do CPF são calculados a partir dos nove primeiros. Isso dá
 * uma forma barata de saber se uma sequência de onze dígitos é um CPF de verdade ou só
 * um número qualquer — e é o que permite escolher, entre as hipóteses do reconhecedor de
 * voz, aquela em que o CPF fecha a conta.
 */
public final class Cpf {

    private static final int LENGTH = 11;

    /** Sequências de onze algarismos seguidos, sem nada grudado nas pontas. */
    private static final Pattern ELEVEN_DIGITS = Pattern.compile("(?<!\\d)(\\d{11})(?!\\d)");

    private Cpf() {
    }

    /**
     * Confere os dois dígitos verificadores.
     *
     * @param digits onze algarismos, sem pontuação
     */
    public static boolean isValid(String digits) {
        if (digits == null || digits.length() != LENGTH || !digits.chars().allMatch(Character::isDigit)) {
            return false;
        }
        // 00000000000, 11111111111 e afins passam na conta, mas não são CPF de ninguém.
        if (digits.chars().distinct().count() == 1) {
            return false;
        }
        return digits.charAt(9) == checkDigit(digits, 9) && digits.charAt(10) == checkDigit(digits, 10);
    }

    /** True se houver em {@code text} alguma sequência de onze dígitos que seja um CPF. */
    public static boolean containsValid(String text) {
        if (text == null) {
            return false;
        }
        Matcher matcher = ELEVEN_DIGITS.matcher(text);
        while (matcher.find()) {
            if (isValid(matcher.group(1))) {
                return true;
            }
        }
        return false;
    }

    /** Põe a pontuação (000.000.000-00) em todo CPF válido encontrado no texto. */
    public static String format(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = ELEVEN_DIGITS.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String digits = matcher.group(1);
            matcher.appendReplacement(out, isValid(digits) ? punctuate(digits) : digits);
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String punctuate(String digits) {
        return digits.substring(0, 3) + '.' + digits.substring(3, 6) + '.'
                + digits.substring(6, 9) + '-' + digits.substring(9);
    }

    /**
     * Calcula um dígito verificador.
     *
     * Soma os algarismos anteriores com pesos que caem de {@code position + 1} até 2; o
     * resto da divisão por 11 define o dígito, e restos 0 e 1 viram zero.
     */
    private static char checkDigit(String digits, int position) {
        int sum = 0;
        for (int i = 0; i < position; i++) {
            sum += (digits.charAt(i) - '0') * (position + 1 - i);
        }
        int rest = sum % 11;
        return (char) ('0' + (rest < 2 ? 0 : 11 - rest));
    }
}
