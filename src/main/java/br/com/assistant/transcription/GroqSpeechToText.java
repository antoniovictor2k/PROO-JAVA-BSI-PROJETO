package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Transcrição com a API do Groq (compatível com OpenAI Whisper).
 *
 * Envia um POST multipart para {@code /audio/transcriptions} com o arquivo de áudio
 * e devolve o campo {@code text} da resposta.
 */
public class GroqSpeechToText implements SpeechToText {

    private static final String DEFAULT_BASE_URL = "https://api.groq.com/openai/v1";
    private static final String LANGUAGE = "pt";
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private final String apiKey;
    private final String model;
    private final String baseUrl;
    private final Duration timeout;

    public GroqSpeechToText(String apiKey, String model) {
        this(apiKey, model, DEFAULT_BASE_URL, DEFAULT_TIMEOUT);
    }

    /** Construtor com URL base e timeout (usado nos testes com servidor local). */
    public GroqSpeechToText(String apiKey, String model, String baseUrl, Duration timeout) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Chave do Groq é obrigatória");
        }
        this.apiKey = apiKey;
        this.model = (model == null || model.isBlank()) ? "whisper-large-v3-turbo" : model;
        this.baseUrl = baseUrl;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public String name() {
        return "groq";
    }

    @Override
    public String transcribe(AudioAttachment audio) {
        String boundary = "----assistant-bot-" + System.nanoTime();
        byte[] body = buildMultipart(audio, boundary);

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/audio/transcriptions"))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 429 || status >= 500) {
                throw new TranscriptionException("Groq respondeu HTTP " + status, true);
            }
            if (status >= 400) {
                throw new TranscriptionException("Groq respondeu HTTP " + status + ": " + preview(response.body()), false);
            }
            return extractText(response.body());
        } catch (HttpTimeoutException e) {
            throw new TranscriptionException("Tempo esgotado ao chamar o Groq", true, e);
        } catch (IOException e) {
            throw new TranscriptionException("Falha de rede ao chamar o Groq: " + e.getMessage(), true, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TranscriptionException("Transcrição interrompida", true, e);
        }
    }

    private byte[] buildMultipart(AudioAttachment audio, String boundary) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            writeField(out, boundary, "model", model);
            writeField(out, boundary, "language", LANGUAGE);
            writeField(out, boundary, "response_format", "json");

            String filename = "audio." + audio.fileExtension();
            out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Type: " + audio.baseMimeType() + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(audio.data());
            out.write("\r\n".getBytes(StandardCharsets.UTF_8));

            out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new TranscriptionException("Falha ao montar o multipart do Groq", false, e);
        }
        return out.toByteArray();
    }

    private static void writeField(ByteArrayOutputStream out, String boundary, String name, String value)
            throws IOException {
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n")
                .getBytes(StandardCharsets.UTF_8));
        out.write(value.getBytes(StandardCharsets.UTF_8));
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private String extractText(String body) {
        try {
            JsonNode root = json.readTree(body);
            String text = root.path("text").asText("").strip();
            if (text.isEmpty()) {
                throw new TranscriptionException("Groq retornou resposta vazia", false);
            }
            return text;
        } catch (IOException e) {
            throw new TranscriptionException("Resposta do Groq não é JSON válido", false, e);
        }
    }

    private static String preview(String body) {
        if (body == null) {
            return "(vazio)";
        }
        return body.length() > 200 ? body.substring(0, 200) + "..." : body;
    }
}
