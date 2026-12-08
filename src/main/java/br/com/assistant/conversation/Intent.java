package br.com.assistant.conversation;

/** O que o cliente quis dizer com a mensagem. */
public enum Intent {
    /** Oi, bom dia, e aí. */
    GREETING,
    /** Segunda via da conta, boleto, fatura. */
    SECOND_COPY,
    /** Consulta de débitos: quanto deve, contas em aberto. */
    DEBTS,
    /** Sim, isso, pode seguir. */
    CONFIRM,
    /** Não, não é isso. */
    DENY,
    /** Cancela, deixa pra lá. */
    CANCEL,
    /** Tchau, obrigado. */
    GOODBYE,
    /** Só informou um dado, como o CPF. */
    PROVIDE_DATA,
    /** Não deu para entender. */
    UNKNOWN;

    /** true para os pedidos que o Tonhão resolve com a empresa. */
    public boolean isRequest() {
        return this == SECOND_COPY || this == DEBTS;
    }

    /** Converte o texto devolvido pela IA, aceitando caixa e espaços diferentes. */
    public static Intent parse(String value) {
        if (value == null) {
            return UNKNOWN;
        }
        try {
            return valueOf(value.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return UNKNOWN;
        }
    }
}
