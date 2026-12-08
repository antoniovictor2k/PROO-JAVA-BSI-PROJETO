package br.com.assistant.conversation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

/**
 * Interpreta a mensagem com um modelo de linguagem da NVIDIA (build.nvidia.com).
 *
 * A transcrição de voz às vezes troca palavras ("segunda vida da equatorio"); o modelo
 * deduz o que a pessoa quis dizer e devolve um JSON com a intenção, a empresa e o CPF.
 * Usa a mesma chave da transcrição. A NVIDIA só ouve e entende: a voz da resposta é outra.
 */
public class NvidiaIntentRecognizer implements IntentRecognizer {

    /** Endpoint no formato da OpenAI, comum a todos os modelos de texto da NVIDIA. */
    public static final String DEFAULT_ENDPOINT = "https://integrate.api.nvidia.com/v1/chat/completions";

    /**
     * Modelo pequeno e sem etapa de raciocínio: responde em cerca de um segundo. Os modelos
     * que "pensam" antes acertam o mesmo nesta tarefa, mas demoram bem mais.
     */
    public static final String DEFAULT_MODEL = "nvidia/nemotron-3.5-bolt-e4b";

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(15);

    private static final int MAX_TOKENS = 200;
    private static final int PREVIEW_LENGTH = 200;

    private static final String INSTRUCTIONS = """
            Você interpreta mensagens de clientes do Tonhão, um assistente brasileiro que pega \
            segunda via de conta e consulta débitos nas empresas. O texto pode vir de uma \
            transcrição de voz, com palavras erradas ou sem sentido: deduza o que a pessoa quis dizer.
            Empresas conhecidas: %s.
            Intenções:
            GREETING (oi, bom dia), SECOND_COPY (segunda via, boleto, fatura), \
            DEBTS (débitos, quanto devo, contas em aberto), CONFIRM (sim, isso, pode), \
            DENY (não, está errado), CANCEL (cancela, deixa pra lá), \
            GOODBYE (tchau, obrigado e mais nada), PROVIDE_DATA (só informa um dado, como CPF \
            ou nome da empresa), UNKNOWN (não tem a ver com nada disso).
            Se a mensagem cumprimenta e também pede algo ("oi, quero a segunda via"), \
            a intenção é o pedido, não o cumprimento.
            Ponto da conversa: %s.
            Responda SÓ com JSON, sem explicação:
            {"intent":"...","company":"nome da lista ou null","cpf":"só dígitos ou null","corrected":"frase corrigida"}
            """;

    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private final String apiKey;
    private final String endpoint;
    private final String model;
    private final Duration timeout;

    public NvidiaIntentRecognizer(String apiKey, String endpoint, String model, Duration timeout) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Chave da NVIDIA é obrigatória");
        }
        this.apiKey = apiKey;
        this.endpoint = (endpoint == null || endpoint.isBlank()) ? DEFAULT_ENDPOINT : endpoint;
        this.model = (model == null || model.isBlank()) ? DEFAULT_MODEL : model;
        this.timeout = timeout == null ? DEFAULT_TIMEOUT : timeout;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public String name() {
        return "nvidia";
    }

    @Override
    public Understanding understand(String text, String context) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody(text, context)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 401 || status == 403) {
                throw new IntentRecognitionException("a NVIDIA recusou a chave (HTTP " + status + ")");
            }
            if (status == 404 || status == 410) {
                throw new IntentRecognitionException("o modelo \"" + model + "\" não está disponível"
                        + " na NVIDIA (HTTP " + status + "). Troque ai.model no config.properties");
            }
            if (status >= 400) {
                throw new IntentRecognitionException(
                        "NVIDIA respondeu HTTP " + status + ": " + preview(response.body()));
            }
            return parse(response.body(), text);
        } catch (HttpTimeoutException e) {
            throw new IntentRecognitionException("a IA demorou demais para responder", e);
        } catch (IOException e) {
            throw new IntentRecognitionException("falha de rede ao chamar a IA: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IntentRecognitionException("interpretação interrompida", e);
        }
    }

    /** Corpo do pedido: instruções do sistema e a mensagem do cliente. */
    String requestBody(String text, String context) {
        ObjectNode body = json.createObjectNode();
        body.put("model", model);
        body.put("temperature", 0);
        body.put("max_tokens", MAX_TOKENS);
        ArrayNode messages = body.putArray("messages");
        messages.addObject()
                .put("role", "system")
                .put("content", INSTRUCTIONS.formatted(String.join(", ", Companies.names()),
                        context == null || context.isBlank() ? "início da conversa" : context));
        messages.addObject().put("role", "user").put("content", text);
        return body.toString();
    }

    /** Lê o JSON que o modelo escreveu dentro da resposta. */
    Understanding parse(String body, String originalText) {
        try {
            String content = json.readTree(body).path("choices").path(0).path("message").path("content").asText("");
            int start = content.indexOf('{');
            int end = content.lastIndexOf('}');
            if (start < 0 || end <= start) {
                throw new IntentRecognitionException("a IA não devolveu JSON: " + preview(content));
            }
            JsonNode answer = json.readTree(content.substring(start, end + 1));
            String corrected = text(answer, "corrected");
            String cpf = text(answer, "cpf");
            if (cpf != null) {
                cpf = cpf.replaceAll("\\D", "");
                if (cpf.length() != 11) {
                    cpf = null;
                }
            }
            return new Understanding(
                    Intent.parse(text(answer, "intent")),
                    Companies.canonical(text(answer, "company")).orElse(null),
                    cpf,
                    corrected == null ? originalText : corrected,
                    name());
        } catch (IOException e) {
            throw new IntentRecognitionException("resposta da IA não é JSON válido", e);
        }
    }

    /** Campo de texto do JSON; null quando falta, é nulo ou veio escrito "null". */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String s = value.asText("").strip();
        return s.isEmpty() || "null".equalsIgnoreCase(s) ? null : s;
    }

    private static String preview(String body) {
        if (body == null || body.isBlank()) {
            return "(vazio)";
        }
        return body.length() > PREVIEW_LENGTH ? body.substring(0, PREVIEW_LENGTH) + "..." : body;
    }
}
