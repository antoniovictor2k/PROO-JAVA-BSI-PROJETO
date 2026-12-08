package br.com.assistant.conversation;

import java.util.List;

/**
 * Interpreta a mensagem por palavras-chave, sem internet.
 *
 * É a reserva da IA: entende os pedidos comuns e tolera algum erro de transcrição nas
 * palavras maiores ("segunda vida" vira segunda via), mas não deduz frases soltas como a IA.
 */
public class KeywordIntentRecognizer implements IntentRecognizer {

    private static final List<String> CANCEL = List.of(
            "cancela", "cancelar", "cancele", "deixa pra la", "deixa para la", "esquece", "desisto");
    private static final List<String> SECOND_COPY = List.of(
            "segunda via", "2 via", "2a via", "boleto", "fatura", "conta de luz", "conta de agua");
    private static final List<String> DEBTS = List.of(
            "debito", "debitos", "devendo", "quanto devo", "em aberto", "pendencia", "pendencias");
    private static final List<String> DENY = List.of("nao", "errado", "negativo", "nada disso");
    private static final List<String> CONFIRM = List.of(
            "sim", "isso", "pode", "confirmo", "confirma", "exato", "correto", "beleza", "ok", "uhum", "certo");
    private static final List<String> GOODBYE = List.of(
            "tchau", "ate mais", "ate logo", "obrigado", "obrigada", "brigado", "valeu", "falou");
    private static final List<String> GREETING = List.of(
            "oi", "ola", "bom dia", "boa tarde", "boa noite", "e ai", "opa", "tonhao");

    @Override
    public String name() {
        return "palavras-chave";
    }

    @Override
    public Understanding understand(String text, String context) {
        String normalized = " " + TextMatching.normalize(text) + " ";
        String company = Companies.findIn(text).orElse(null);
        String cpf = TextMatching.findElevenDigits(text);

        // A ordem importa: "não, quero a segunda via" é pedido, e "não pode" é negação.
        Intent intent;
        if (has(normalized, CANCEL)) {
            intent = Intent.CANCEL;
        } else if (has(normalized, SECOND_COPY) || soundsLikeSecondCopy(text)) {
            intent = Intent.SECOND_COPY;
        } else if (has(normalized, DEBTS)) {
            intent = Intent.DEBTS;
        } else if (cpf != null) {
            intent = Intent.PROVIDE_DATA;
        } else if (has(normalized, DENY)) {
            intent = Intent.DENY;
        } else if (has(normalized, CONFIRM)) {
            intent = Intent.CONFIRM;
        } else if (has(normalized, GOODBYE)) {
            intent = Intent.GOODBYE;
        } else if (has(normalized, GREETING)) {
            intent = Intent.GREETING;
        } else if (company != null) {
            intent = Intent.PROVIDE_DATA; // respondeu só o nome da empresa
        } else {
            intent = Intent.UNKNOWN;
        }
        return new Understanding(intent, company, cpf, text, name());
    }

    private static boolean has(String normalized, List<String> terms) {
        for (String term : terms) {
            if (normalized.contains(" " + term + " ")) {
                return true;
            }
        }
        return false;
    }

    /** "segunda vida", "segunda viá": a transcrição costuma errar a palavra "via". */
    private static boolean soundsLikeSecondCopy(String text) {
        List<String> words = TextMatching.words(text);
        for (int i = 0; i + 1 < words.size(); i++) {
            if (TextMatching.sounds(words.get(i), "segunda") && words.get(i + 1).startsWith("vi")) {
                return true;
            }
        }
        return false;
    }
}
