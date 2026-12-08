package br.com.assistant.messaging;

/**
 * Porta de saída para envio de mensagens (padrão Adapter).
 * O restante do sistema depende só desta interface, então trocar
 * a biblioteca de conexão exige apenas uma nova implementação.
 */
public interface MessagingGateway {

    /**
     * Envia uma mensagem de texto.
     *
     * @param toNumber número de destino (55 + DDD + número, só dígitos)
     * @param text     conteúdo da mensagem
     * @throws MessagingException se o envio falhar
     */
    void sendText(String toNumber, String text);

    /**
     * Envia um arquivo de áudio.
     *
     * @param toNumber número de destino (55 + DDD + número, só dígitos)
     * @param audio    áudio já pronto para enviar
     * @throws MessagingException se o envio falhar
     */
    void sendAudio(String toNumber, AudioAttachment audio);

    /**
     * Toca no botão de resposta rápida com esse texto, na última mensagem da conversa.
     *
     * @return false se o canal não tem botões ou o botão não foi achado
     */
    default boolean clickOption(String toNumber, String label) {
        return false;
    }

    /** Mensagens recebidas desde a última que nós mandamos, da mais antiga para a mais nova. */
    default java.util.List<String> recentIncoming(String number, int count) {
        return java.util.List.of();
    }
}
