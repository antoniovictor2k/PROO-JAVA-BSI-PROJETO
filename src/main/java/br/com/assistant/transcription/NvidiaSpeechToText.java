package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConversionException;
import br.com.assistant.messaging.AudioConverter;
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
 * Transcrição com a API de voz da NVIDIA (modelo Parakeet, hospedado no build.nvidia.com).
 *
 * O endpoint segue o mesmo formato do Whisper da OpenAI: POST multipart em
 * {@code /v1/audio/transcriptions} com o arquivo e o código do idioma.
 *
 * <p>O serviço aceita WAV, então o áudio do WhatsApp (OGG/Opus) é convertido antes pelo
 * {@link AudioConverter}, o mesmo caminho já usado pela transcrição local.
 */
public class NvidiaSpeechToText implements SpeechToText {

    /** Endereço do Parakeet hospedado. Fica configurável porque a NVIDIA troca de função. */
    public static final String DEFAULT_ENDPOINT =
            "https://2b940e91-a70e-4483-a958-d50408b96589.invocation.api.nvcf.nvidia.com"
                    + "/v1/audio/transcriptions";

    /**
     * O Parakeet hospedado é do conjunto europeu de idiomas: ele responde
     * {@code HTTP 404 Model not found for language pt-BR}. O modelo de português de
     * Portugal entende bem o português do Brasil, então é esse o padrão.
     */
    public static final String DEFAULT_LANGUAGE = "pt-PT";

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);
    private static final int PREVIEW_LENGTH = 200;

    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private final String apiKey;
    private final String endpoint;
    private final String language;
    private final AudioConverter converter;
    private final Duration timeout;

    public NvidiaSpeechToText(String apiKey, String endpoint, String language, AudioConverter converter) {
        this(apiKey, endpoint, language, converter, DEFAULT_TIMEOUT);
    }

    /** Construtor com timeout próprio, usado nos testes com servidor local. */
    public NvidiaSpeechToText(String apiKey, String endpoint, String language,
                              AudioConverter converter, Duration timeout) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Chave da NVIDIA é obrigatória");
        }
        this.apiKey = apiKey;
        this.endpoint = (endpoint == null || endpoint.isBlank()) ? DEFAULT_ENDPOINT : endpoint;
        this.language = (language == null || language.isBlank()) ? DEFAULT_LANGUAGE : language;
        this.converter = converter;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public String name() {
        return "nvidia";
    }

    @Override
    public String transcribe(AudioAttachment audio) {
        AudioAttachment wav = toWav(audio);
        String boundary = "----assistant-bot-" + System.nanoTime();
        byte[] body = buildMultipart(wav, boundary);

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json")
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 401 || status == 403) {
                throw new TranscriptionException(
                        "a NVIDIA recusou a chave (HTTP " + status + "). Confira nvidia.api-key"
                                + " no config.properties", false);
            }
            if (status == 402) {
                throw new TranscriptionException(
                        "créditos da NVIDIA esgotados (HTTP 402)", false);
            }
            if (status == 429 || status >= 500) {
                throw new TranscriptionException("NVIDIA respondeu HTTP " + status, true);
            }
            if (status == 404 && response.body() != null && response.body().contains("language")) {
                throw new TranscriptionException(
                        "a NVIDIA não tem modelo para o idioma \"" + language
                                + "\". Use pt-PT em nvidia.language no config.properties", false);
            }
            if (status >= 400) {
                throw new TranscriptionException(
                        "NVIDIA respondeu HTTP " + status + ": " + preview(response.body()), false);
            }
            return extractText(response.body());
        } catch (HttpTimeoutException e) {
            throw new TranscriptionException("Tempo esgotado ao chamar a NVIDIA", true, e);
        } catch (IOException e) {
            throw new TranscriptionException("Falha de rede ao chamar a NVIDIA: " + e.getMessage(), true, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TranscriptionException("Transcrição interrompida", true, e);
        }
    }

    /** O serviço não aceita OGG/Opus: converte antes, pelo navegador. */
    private AudioAttachment toWav(AudioAttachment audio) {
        if ("audio/wav".equals(audio.baseMimeType()) || converter == null) {
            return audio;
        }
        try {
            return converter.toWav16kMono(audio);
        } catch (AudioConversionException e) {
            throw new TranscriptionException("Não consegui converter o áudio: " + e.getMessage(), false, e);
        }
    }

    private byte[] buildMultipart(AudioAttachment audio, String boundary) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            writeField(out, boundary, "language", language);

            out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Disposition: form-data; name=\"file\"; filename=\"audio."
                    + audio.fileExtension() + "\"\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(("Content-Type: " + audio.baseMimeType() + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(audio.data());
            out.write("\r\n".getBytes(StandardCharsets.UTF_8));

            out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new TranscriptionException("Falha ao montar o multipart da NVIDIA", false, e);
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

    /** A resposta traz o texto em {@code text}; alguns modelos usam {@code results}. */
    private String extractText(String body) {
        try {
            JsonNode root = json.readTree(body);
            String text = root.path("text").asText("").strip();
            if (text.isEmpty()) {
                text = root.path("results").path(0).path("transcript").asText("").strip();
            }
            if (text.isEmpty()) {
                throw new TranscriptionException(
                        "NVIDIA retornou resposta sem texto: " + preview(body), false);
            }
            return text;
        } catch (IOException e) {
            throw new TranscriptionException("Resposta da NVIDIA não é JSON válido", false, e);
        }
    }

    private static String preview(String body) {
        if (body == null || body.isBlank()) {
            return "(vazio)";
        }
        return body.length() > PREVIEW_LENGTH ? body.substring(0, PREVIEW_LENGTH) + "..." : body;
    }
}
