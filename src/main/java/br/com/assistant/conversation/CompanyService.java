package br.com.assistant.conversation;

/**
 * Canal com as empresas (padrão Strategy).
 *
 * Hoje só existe a {@link SimulatedCompanyService}, com dados fictícios. A integração de
 * verdade com cada empresa entra como outra implementação, sem mexer na conversa.
 */
public interface CompanyService {

    /**
     * @throws CompanyUnavailableException se a empresa não responder
     */
    Bill fetch(String company, Service service, String cpf);
}
