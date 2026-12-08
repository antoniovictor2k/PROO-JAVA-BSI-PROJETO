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
}
