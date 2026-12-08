package br.com.assistant.conversation;

/**
 * Estado da conversa com um contato: em que ponto do roteiro estamos e o que já se sabe.
 *
 * O {@link Assistant} decide a próxima fala olhando o {@link Stage} atual (máquina de estados).
 */
public class Conversation {

    /** Ponto do roteiro. */
    public enum Stage {
        /** Nada em andamento: esperando um pedido. */
        IDLE,
        /** Falta a empresa do pedido. */
        AWAITING_COMPANY,
        /** Pedido montado: esperando o sim ou o não. */
        AWAITING_CONFIRMATION,
        /** Confirmado, mas falta o CPF. */
        AWAITING_CPF,
        /** A empresa pediu um dado que o cliente ainda não tinha dado. */
        AWAITING_COMPANY_DATA
    }

    private Stage stage = Stage.IDLE;
    private boolean introduced;
    private Service service;
    private String company;
    private String cpf;
    /** Dados que a empresa pediu e o cliente informou (ex.: número da instalação). */
    private final java.util.Map<String, String> extraData = new java.util.LinkedHashMap<>();
    private String pendingField;

    public Stage stage() {
        return stage;
    }

    void moveTo(Stage next) {
        this.stage = next;
    }

    /** true depois da primeira resposta: dali em diante a saudação é de quem já se conhece. */
    public boolean introduced() {
        return introduced;
    }

    void markIntroduced() {
        this.introduced = true;
    }

    public Service service() {
        return service;
    }

    public String company() {
        return company;
    }

    /** CPF informado; fica guardado para os próximos pedidos. */
    public String cpf() {
        return cpf;
    }

    void request(Service service, String company) {
        this.service = service;
        if (company != null) {
            this.company = company;
        }
    }

    void setCompany(String company) {
        this.company = company;
    }

    void setCpf(String cpf) {
        this.cpf = cpf;
    }

    /** Dado que a empresa pediu e está esperando resposta do cliente. */
    public String pendingField() {
        return pendingField;
    }

    void askedFor(String field) {
        this.pendingField = field;
        this.stage = Stage.AWAITING_COMPANY_DATA;
    }

    void answer(String value) {
        if (pendingField != null && pendingField.toLowerCase().contains("cpf")) {
            cpf = value.replaceAll("\\D", ""); // fica guardado para o resto da conversa
        } else if (pendingField != null) {
            extraData.put(pendingField, value);
        }
        pendingField = null;
    }

    /** Tudo o que a empresa pode pedir: o CPF e os dados extras já informados. */
    java.util.Map<String, String> companyData() {
        java.util.Map<String, String> data = new java.util.LinkedHashMap<>(extraData);
        if (cpf != null) {
            data.put(CompanyService.CPF, cpf);
        }
        return data;
    }

    /** Pedido para outro titular: esquece o CPF e os dados extras do anterior. */
    void forgetCustomer() {
        cpf = null;
        extraData.clear();
        pendingField = null;
    }

    /** Encerra o pedido atual. O CPF e a apresentação continuam valendo. */
    void reset() {
        stage = Stage.IDLE;
        service = null;
        company = null;
        pendingField = null;
    }

    /** O ponto da conversa descrito para a IA, que interpreta melhor sabendo o contexto. */
    String describeForAi() {
        return switch (stage) {
            case IDLE -> "nenhum pedido em andamento";
            case AWAITING_COMPANY -> "o assistente perguntou de qual empresa é a " + service.spoken();
            case AWAITING_CONFIRMATION -> "o assistente perguntou se confirma a " + service.spoken()
                    + " da " + company + " (sim ou não)";
            case AWAITING_CPF -> "o assistente pediu o CPF do cliente";
            case AWAITING_COMPANY_DATA -> "o assistente pediu ao cliente o seguinte dado: " + pendingField;
        };
    }
}
