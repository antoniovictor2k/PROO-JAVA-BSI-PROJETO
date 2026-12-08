package br.com.assistant.conversation;

/**
 * Interpreta o que o cliente quis dizer (padrão Strategy).
 *
 * Há uma implementação com IA ({@link NvidiaIntentRecognizer}), que entende frases com
 * palavras trocadas pela transcrição, e outra por palavras-chave
 * ({@link KeywordIntentRecognizer}), que funciona sem internet.
 */
public interface IntentRecognizer {

    /** Nome curto, usado no log. */
    String name();

    /**
     * @param text    mensagem do cliente (escrita ou transcrita)
     * @param context em que ponto da conversa estamos, em português (ex.: "o assistente pediu o CPF")
     * @throws IntentRecognitionException se o serviço não responder
     */
    Understanding understand(String text, String context);
}
