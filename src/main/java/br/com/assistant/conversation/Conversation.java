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
        AWAITING_CPF
    }

    private Stage stage = Stage.IDLE;
    private boolean introduced;
    private Service service;
    private String company;
    private String cpf;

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

    /** Encerra o pedido atual. O CPF e a apresentação continuam valendo. */
    void reset() {
        stage = Stage.IDLE;
        service = null;
        company = null;
    }

    /** O ponto da conversa descrito para a IA, que interpreta melhor sabendo o contexto. */
    String describeForAi() {
        return switch (stage) {
            case IDLE -> "nenhum pedido em andamento";
            case AWAITING_COMPANY -> "o assistente perguntou de qual empresa é a " + service.spoken();
            case AWAITING_CONFIRMATION -> "o assistente perguntou se confirma a " + service.spoken()
                    + " da " + company + " (sim ou não)";
            case AWAITING_CPF -> "o assistente pediu o CPF do cliente";
        };
    }
}
