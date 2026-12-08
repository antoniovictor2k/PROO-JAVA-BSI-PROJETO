package br.com.assistant.conversation;

import java.util.Map;

/**
 * Canal com as empresas (padrão Strategy).
 *
 * A {@link SimulatedCompanyService} devolve dados fictícios; a conversa de verdade com o robô
 * de atendimento da empresa pelo WhatsApp entra como outra implementação, sem mexer na conversa.
 */
public interface CompanyService {

    /** Chave do CPF em {@code data}. */
    String CPF = "CPF";

    /**
     * @param data dados do cliente que a empresa pode pedir: CPF e o que mais o cliente já informou
     * @throws CompanyUnavailableException se a empresa não responder ou não conseguir atender
     * @throws MissingDataException        se a empresa pedir um dado que o cliente ainda não deu
     */
    Bill fetch(String company, Service service, Map<String, String> data);
}
