package br.com.assistant.transcription;

import br.com.assistant.text.Cpf;
import br.com.assistant.text.SpokenNumbers;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Procura, entre as hipóteses do reconhecedor, aquela em que o CPF fecha a conta.
 *
 * <p>Ditado dígito a dígito é o caso em que o Vosk mais erra: ele prefere a palavra comum
 * à rara e troca "um" por "onze", "dois" por "dos". A hipótese certa costuma estar entre
 * as primeiras da lista, só não é a mais bem pontuada — porque o reconhecedor não sabe
 * que ali deveria haver um CPF. Os dígitos verificadores sabem.
 *
 * <p>A busca só vale a pena quando a frase parece ter um documento, então quem chama
 * decide com {@link #looksLikeDocument(String)} antes de pagar uma segunda passada.
 */
final class VoskNumberSearch {

    private static final Logger log = LoggerFactory.getLogger(VoskNumberSearch.class);

    /** Sequência longa de algarismos: candidata a documento mesmo sem a palavra "cpf". */
    private static final Pattern LONG_NUMBER = Pattern.compile("\\d{10,}");

    private static final Pattern MENTIONS_CPF = Pattern.compile("(?i)(?<!\\w)cpf(?!\\w)");

    private VoskNumberSearch() {
    }

    /**
     * True quando vale rodar a segunda passada: o texto cita CPF ou traz uma sequência
     * longa de algarismos, e nenhum CPF válido apareceu ainda.
     */
    static boolean looksLikeDocument(String text) {
        if (text == null || text.isBlank() || Cpf.containsValid(text)) {
            return false;
        }
        return MENTIONS_CPF.matcher(text).find() || LONG_NUMBER.matcher(text).find();
    }

    /**
     * Primeira hipótese cujos números formam um CPF válido.
     *
     * @param alternatives o nó {@code alternatives} devolvido pelo Vosk
     * @return o texto já com algarismos, ou vazio se nenhuma hipótese fechar a conta
     */
    static Optional<String> firstWithValidCpf(JsonNode alternatives) {
        if (alternatives == null || !alternatives.isArray()) {
            return Optional.empty();
        }
        int position = 0;
        for (JsonNode alternative : alternatives) {
            position++;
            String text = SpokenNumbers.toDigits(alternative.path("text").asText("").strip());
            if (Cpf.containsValid(text)) {
                log.info("CPF válido encontrado na hipótese {} do reconhecedor", position);
                return Optional.of(text);
            }
        }
        log.debug("Nenhuma das {} hipóteses formou um CPF válido", position);
        return Optional.empty();
    }
}
