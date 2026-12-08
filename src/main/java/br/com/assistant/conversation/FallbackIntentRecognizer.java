package br.com.assistant.conversation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Tenta os intérpretes em ordem (padrão Chain of Responsibility).
 *
 * Fica com a primeira resposta que entendeu algo. Se a IA falhar ou não entender, as
 * palavras-chave ainda têm a chance de reconhecer o pedido.
 */
public class FallbackIntentRecognizer implements IntentRecognizer {

    private static final Logger log = LoggerFactory.getLogger(FallbackIntentRecognizer.class);

    private final List<IntentRecognizer> recognizers;

    public FallbackIntentRecognizer(List<IntentRecognizer> recognizers) {
        if (recognizers == null || recognizers.isEmpty()) {
            throw new IllegalArgumentException("Informe ao menos um intérprete");
        }
        this.recognizers = List.copyOf(recognizers);
    }

    @Override
    public String name() {
        return "fallback(" + String.join(",", recognizers.stream().map(IntentRecognizer::name).toList()) + ")";
    }

    @Override
    public Understanding understand(String text, String context) {
        Understanding last = null;
        for (IntentRecognizer recognizer : recognizers) {
            try {
                Understanding result = recognizer.understand(text, context);
                if (result.intent() != Intent.UNKNOWN) {
                    return result;
                }
                if (last == null) {
                    last = result; // a IA não entendeu: guarda a frase corrigida dela
                }
            } catch (RuntimeException e) {
                log.warn("Interpretação: {} falhou ({}); tentando o próximo", recognizer.name(), e.getMessage());
            }
        }
        return last != null ? last : Understanding.unknown(text, name());
    }
}
