package br.com.assistant.company;

import br.com.assistant.conversation.Service;

import java.util.List;
import java.util.Set;

/**
 * Decide a próxima resposta para o robô de atendimento da empresa (padrão Strategy).
 *
 * Só vê a conversa com os dados pessoais trocados por marcadores ({@code {CPF}}): quem troca
 * o marcador pelo valor real é o {@link CompanyAgent}, na hora de enviar.
 */
public interface AgentBrain {

    /**
     * @param transcript conversa até agora, já mascarada, com linhas "Empresa: ..." e "Você: ..."
     * @param knownData  nomes dos dados que podem ser enviados (ex.: CPF)
     */
    AgentDecision decide(String company, Service service, List<String> transcript, Set<String> knownData);

    /**
     * Escolhe, entre as opções que a empresa mostrou, a que mais combina com o pedido do cliente.
     * Usado quando nenhuma regra fixa sabe qual é a certa.
     *
     * @param question mensagem da empresa, já mascarada
     * @return uma das {@code options}, ou null se não souber
     */
    default String choose(String company, Service service, String question, List<String> options) {
        return null;
    }
}
