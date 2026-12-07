package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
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
import java.util.Base64;

/**
 * Transcrição com a API do Google Gemini (modelo configurável).
 *
 * Envia o áudio em base64 dentro de {@code inline_data} para {@code generateContent}
 * e devolve o texto da primeira parte da resposta.
 */
public class GeminiSpeechToText implements SpeechToText {

    private static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
    private static final String PROMPT = "Transcreva este áudio em português, sem comentários.";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private final String apiKey;
    private final String model;
    private final String baseUrl;
    private final Duration timeout;

    public GeminiSpeechToText(String apiKey, String model) {
        this(apiKey, model, DEFAULT_BASE_URL, DEFAULT_TIMEOUT);
    }

    /** Construtor com URL base e timeout (usado nos testes com servidor local). */
    public GeminiSpeechToText(String apiKey, String model, String baseUrl, Duration timeout) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Chave do Gemini é obrigatória");
        }
        this.apiKey = apiKey;
        this.model = (model == null || model.isBlank()) ? "gemini-3.8-flash" : model;
        this.baseUrl = baseUrl;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public String name() {
        return "gemini";
    }

    @Override
    public String transcribe(AudioAttachment audio) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/models/" + model + ":generateContent?key=" + apiKey))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(buildBody(audio)))
                    .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            // 402: créditos da conta esgotados. Insistir não adianta e a mensagem precisa ser clara,
            // senão o erro é confundido com sobrecarga do servidor.
            if (status == 402) {
                throw new TranscriptionException(
                        "créditos do Gemini esgotados (HTTP 402). Veja o faturamento em ai.studio/projects"
                                + " ou use o Groq preenchendo groq.api-key", false);
            }
            if (status == 429 || status >= 500) {
                throw new TranscriptionException("Gemini respondeu HTTP " + status, true);
            }
            if (status >= 400) {
                throw new TranscriptionException("Gemini respondeu HTTP " + status + ": " + preview(response.body()), false);
            }
            return extractText(response.body());
        } catch (HttpTimeoutException e) {
            throw new TranscriptionException("Tempo esgotado ao chamar o Gemini", true, e);
        } catch (IOException e) {
            throw new TranscriptionException("Falha de rede ao chamar o Gemini: " + e.getMessage(), true, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TranscriptionException("Transcrição interrompida", true, e);
        }
    }

    private byte[] buildBody(AudioAttachment audio) {
        ObjectNode root = json.createObjectNode();
        ArrayNode contents = root.putArray("contents");
        ObjectNode content = contents.addObject();
        ArrayNode parts = content.putArray("parts");

        parts.addObject().put("text", PROMPT);

        ObjectNode inline = parts.addObject().putObject("inline_data");
        inline.put("mime_type", audio.baseMimeType());
        inline.put("data", Base64.getEncoder().encodeToString(audio.data()));

        try {
            return json.writeValueAsBytes(root);
        } catch (IOException e) {
            throw new TranscriptionException("Falha ao montar o corpo do Gemini", false, e);
        }
    }

    private String extractText(String body) {
        try {
            JsonNode root = json.readTree(body);
            JsonNode candidates = root.path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) {
                throw new TranscriptionException("Gemini não retornou candidatos", false);
            }
            JsonNode parts = candidates.get(0).path("content").path("parts");
            StringBuilder out = new StringBuilder();
            for (JsonNode part : parts) {
                String text = part.path("text").asText("");
                if (!text.isEmpty()) {
                    if (out.length() > 0) {
                        out.append(' ');
                    }
                    out.append(text);
                }
            }
            String text = out.toString().strip();
            if (text.isEmpty()) {
                throw new TranscriptionException("Gemini retornou resposta vazia", false);
            }
            return text;
        } catch (IOException e) {
            throw new TranscriptionException("Resposta do Gemini não é JSON válido", false, e);
        }
    }

    private static String preview(String body) {
        if (body == null) {
            return "(vazio)";
        }
        return body.length() > 200 ? body.substring(0, 200) + "..." : body;
    }
}
