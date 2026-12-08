package br.com.assistant.conversation;

/** Serviços que o Tonhão pede às empresas. */
public enum Service {
    SECOND_COPY("segunda via da conta", "Segunda via da conta", "📄"),
    DEBTS("consulta de débitos", "Consulta de débitos", "🧾");

    private final String spoken;
    private final String title;
    private final String icon;

    Service(String spoken, String title, String icon) {
        this.spoken = spoken;
        this.title = title;
        this.icon = icon;
    }

    /** Título do serviço nos resumos escritos. */
    public String title() {
        return title;
    }

    /** Ícone do serviço nos resumos escritos. */
    public String icon() {
        return icon;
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
