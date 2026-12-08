package br.com.assistant.company;

import br.com.assistant.conversation.Service;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Agente com o modelo de linguagem da NVIDIA: lê a conversa com o robô da empresa e escolhe a
 * próxima resposta (opção do menu, CPF, "sim"...), até a empresa entregar a conta.
 *
 * Não depende do roteiro de cada empresa: os menus mudam e o modelo acompanha.
 */
public class NvidiaAgentBrain implements AgentBrain {

    private static final String INSTRUCTIONS = """
            Você conversa, em nome de um cliente, com o assistente virtual da empresa %s pelo \
            WhatsApp. Objetivo: conseguir a %s do cliente (valor e vencimento da conta).
            Dados que você pode enviar, escrevendo exatamente o marcador (o sistema troca pelo \
            valor real): %s.
            Regras:
            1. Responda menus com o número ou o texto da opção certa. Respostas curtas, como uma pessoa.
            2. Nunca invente dados. Se a empresa pedir um dado que não está na lista, use \
            need_data com o nome do dado em field (ex.: "número da instalação").
            3. Quando a empresa informar o valor e o vencimento, use done com amount (ex.: 123,45), \
            due_date (dd/mm/aaaa) e, em note, a linha digitável ou o código de barras, se houver.
            4. Se a empresa disser que não há contas em aberto, use done com amount 0.
            5. Se não der para conseguir (erro, sistema fora do ar, só atendimento humano), use \
            fail com o motivo em text.
            6. Se a última mensagem da empresa não pede nada (ex.: só "aguarde"), use wait.
            7. Em menus numerados, responda SÓ com o número da opção (ex.: 5), nunca com uma frase.
            9. Se a mensagem da empresa tem uma linha "Opções: [A] [B]", são botões: responda com o texto EXATO de um botão (ex.: "CPF ou CNPJ"), nunca com o dado em si. O dado vai depois, quando a empresa pedir.
            8. Linhas que começam com "Aprendizado:" são lições de conversas anteriores com esta empresa: siga-as.
            Responda SÓ com JSON:
            {"action":"reply|need_data|done|fail|wait","text":"","field":"","amount":"","due_date":"","note":""}
            """;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String apiKey;
    private final String endpoint;
    private final String model;
    private final Duration timeout;

    public NvidiaAgentBrain(String apiKey, String endpoint, String model, Duration timeout) {
        this.apiKey = apiKey;
        this.endpoint = endpoint;
        this.model = model;
        this.timeout = timeout;
    }

    @Override
    public AgentDecision decide(String company, Service service, List<String> transcript, Set<String> knownData) {
        String markers = knownData.stream().map(k -> "{" + k + "}").collect(Collectors.joining(", "));
        try {
            return parse(complete(INSTRUCTIONS.formatted(company, service.spoken(), markers.isEmpty() ? "nenhum" : markers),
                    String.join("\n", transcript), 300));
        } catch (IOException e) {
            throw new IllegalStateException("a IA não devolveu JSON válido: " + e.getMessage(), e);
        }
    }

    private static final String CHOOSE = """
            Você atende um cliente que pediu a %s na empresa %s. O robô da empresa perguntou algo \
            e mostrou opções. Escolha a opção que mais ajuda a conseguir o que o cliente pediu. \
            Se nenhuma servir, escolha a que leva ao assunto mais próximo. \
            Responda SÓ com o número da opção da lista abaixo, nada mais.
            """;

    @Override
    public String choose(String company, Service service, String question, List<String> options) {
        StringBuilder user = new StringBuilder("Mensagem da empresa:\n").append(question).append("\n\nOpções:\n");
        for (int i = 0; i < options.size(); i++) {
            user.append(i + 1).append(". ").append(options.get(i)).append('\n');
        }
        String answer = complete(CHOOSE.formatted(service.spoken(), company), user.toString(), 10);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(answer);
        if (m.find()) {
            int index = Integer.parseInt(m.group()) - 1;
            if (index >= 0 && index < options.size()) {
                return options.get(index);
            }
        }
        return null;
    }

    /** Uma chamada ao modelo: instruções, mensagem, resposta em texto. */
    private String complete(String system, String userText, int maxTokens) {
        ObjectNode body = json.createObjectNode();
        body.put("model", model);
        body.put("temperature", 0);
        body.put("max_tokens", maxTokens);
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", system);
        messages.addObject().put("role", "user").put("content", userText);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("a IA respondeu HTTP " + response.statusCode());
            }
            return json.readTree(response.body()).path("choices").path(0).path("message").path("content").asText("");
        } catch (IOException e) {
            throw new IllegalStateException("falha ao chamar a IA: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("decisão interrompida", e);
        }
    }

    /** Lê o JSON escrito pelo modelo, tolerando texto em volta. */
    AgentDecision parse(String content) throws IOException {
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("a IA não devolveu JSON: " + content);
        }
        JsonNode answer = json.readTree(content.substring(start, end + 1));
        AgentDecision.Action action;
        try {
            action = AgentDecision.Action.valueOf(answer.path("action").asText("wait").strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            action = AgentDecision.Action.WAIT;
        }
        return new AgentDecision(action, text(answer, "text"), text(answer, "field"),
                text(answer, "amount"), text(answer, "due_date"), text(answer, "note"));
    }

    private static String text(JsonNode node, String field) {
        String value = node.path(field).asText("").strip();
        return "null".equalsIgnoreCase(value) ? "" : value;
    }
}
