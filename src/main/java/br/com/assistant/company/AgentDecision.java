package br.com.assistant.company;

/**
 * O que o agente decidiu fazer depois de ler a empresa.
 *
 * @param action  o que fazer
 * @param text    resposta para a empresa (REPLY) ou motivo da falha (FAIL)
 * @param field   dado que falta, em português (NEED_DATA)
 * @param amount  valor da conta, como a empresa escreveu (DONE)
 * @param dueDate vencimento, dd/mm/aaaa (DONE)
 * @param note    informação extra, como a linha digitável (DONE)
 */
public record AgentDecision(Action action, String text, String field, String amount, String dueDate, String note) {

    public enum Action {
        /** Responder a empresa com {@code text}. */
        REPLY,
        /** A empresa pediu um dado que o cliente ainda não deu. */
        NEED_DATA,
        /** A empresa entregou o resultado. */
        DONE,
        /** A empresa não consegue atender. */
        FAIL,
        /** A empresa ainda não terminou de falar: esperar a próxima mensagem. */
        WAIT
    }
}
