package br.com.assistant.conversation;

/** Serviços que o Tonhão pede às empresas. */
public enum Service {
    SECOND_COPY("segunda via da conta"),
    DEBTS("consulta de débitos");

    private final String spoken;

    Service(String spoken) {
        this.spoken = spoken;
    }

    /** Como o serviço aparece nas falas ("a segunda via da conta da Equatorial"). */
    public String spoken() {
        return spoken;
    }

    /** Serviço do pedido, ou null quando a intenção não é um pedido. */
    public static Service of(Intent intent) {
        return switch (intent) {
            case SECOND_COPY -> SECOND_COPY;
            case DEBTS -> DEBTS;
            default -> null;
        };
    }
}
