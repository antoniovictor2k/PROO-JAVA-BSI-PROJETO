package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * Síntese de voz pelo Azure AI Speech, as mesmas vozes neurais do "Ler em voz alta" do Edge.
 *
 * É a forma oficial de usar essas vozes fora do navegador: um POST com o texto em SSML
 * e a chave do recurso no cabeçalho. A resposta já vem em OGG/Opus, o formato das
 * mensagens de voz do próprio WhatsApp.
 *
 * <p>O plano gratuito (F0) cobre 500 mil caracteres de voz neural por mês. Passando disso,
 * o serviço recusa os pedidos até o mês virar, sem cobrar nada.
 */
public class AzureTextToSpeech implements TextToSpeech {

    /** Voz masculina brasileira, a mesma "Antonio" do Edge. */
    public static final String DEFAULT_VOICE = "pt-BR-AntonioNeural";

    /** Região do recurso no Azure. Precisa ser a mesma escolhida ao criar o recurso. */
    public static final String DEFAULT_REGION = "brazilsouth";

    /** Formato pedido ao serviço: Opus num contêiner OGG, como as mensagens de voz. */
    static final String OUTPUT_FORMAT = "ogg-24khz-16bit-mono-opus";

    /** Limite que o projeto impõe a um pedido, bem abaixo do teto do serviço. */
    static final int MAX_CHARS = 3_000;

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);
    private static final int PREVIEW_LENGTH = 200;

    private final HttpClient http;
    private final String apiKey;
    private final String endpoint;
    private final String voice;
    private final Duration timeout;

    public AzureTextToSpeech(String apiKey, String region, String voice) {
        this(apiKey, endpointFor(region), voice, DEFAULT_TIMEOUT);
    }

    /** Construtor com endereço e timeout próprios, usado nos testes com servidor local. */
    AzureTextToSpeech(String apiKey, String endpoint, String voice, Duration timeout) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Chave do Azure Speech é obrigatória");
        }
        this.apiKey = apiKey.strip();
        this.endpoint = endpoint;
        this.voice = (voice == null || voice.isBlank()) ? DEFAULT_VOICE : voice.strip();
        this.timeout = timeout;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    /** Endereço do serviço de voz na região informada (ex.: brazilsouth, eastus). */
    static String endpointFor(String region) {
        String chosen = (region == null || region.isBlank()) ? DEFAULT_REGION : region.strip();
        return "https://" + chosen.toLowerCase(Locale.ROOT)
                + ".tts.speech.microsoft.com/cognitiveservices/v1";
    }

    @Override
    public String name() {
        return "azure";
    }

    @Override
    public AudioAttachment synthesize(String text) {
        if (text == null || text.isBlank()) {
            throw new SpeechSynthesisException("Não há texto para falar");
        }
        if (text.length() > MAX_CHARS) {
            throw new SpeechSynthesisException(
                    "Texto longo demais para o Azure: " + text.length() + " caracteres (máximo "
                            + MAX_CHARS + ")");
        }

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Ocp-Apim-Subscription-Key", apiKey)
                    .header("Content-Type", "application/ssml+xml")
                    .header("X-Microsoft-OutputFormat", OUTPUT_FORMAT)
                    .header("User-Agent", "assistant-bot")
                    .POST(HttpRequest.BodyPublishers.ofString(ssml(text, voice), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            if (status == 401 || status == 403) {
                throw new SpeechSynthesisException("o Azure recusou a chave (HTTP " + status
                        + "). Confira azure.speech-key e azure.speech-region no config.properties");
            }
            if (status == 429) {
                throw new SpeechSynthesisException(
                        "o Azure limitou os pedidos (HTTP 429): cota gratuita do mês esgotada ou pedidos demais");
            }
            if (status >= 400) {
                throw new SpeechSynthesisException(
                        "Azure respondeu HTTP " + status + ": " + preview(response.body()));
            }
            return toAudio(response.body());
        } catch (HttpTimeoutException e) {
            throw new SpeechSynthesisException("Tempo esgotado ao chamar o Azure", e);
        } catch (IOException e) {
            throw new SpeechSynthesisException("Falha de rede ao chamar o Azure: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SpeechSynthesisException("Síntese de voz interrompida", e);
        }
    }

    /**
     * Monta o SSML, o XML que diz ao serviço o que falar e com qual voz.
     *
     * O texto é escapado: um "&" ou "<" vindo da mensagem quebraria o XML, e o serviço
     * responderia 400 em vez de falar.
     */
    static String ssml(String text, String voice) {
        return "<speak version='1.0' xml:lang='pt-BR'>"
                + "<voice name='" + escape(voice) + "'>" + escape(text) + "</voice>"
                + "</speak>";
    }

    private static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /** Confere que o corpo é mesmo um OGG antes de mandar para o WhatsApp. */
    private static AudioAttachment toAudio(byte[] body) {
        if (body == null || body.length < 4
                || !"OggS".equals(new String(body, 0, 4, StandardCharsets.US_ASCII))) {
            throw new SpeechSynthesisException(
                    "O Azure não devolveu um arquivo de áudio: " + preview(body));
        }
        return new AudioAttachment(body, "audio/ogg; codecs=opus");
    }

    private static String preview(byte[] body) {
        if (body == null || body.length == 0) {
            return "(vazio)";
        }
        String text = new String(body, 0, Math.min(body.length, PREVIEW_LENGTH), StandardCharsets.UTF_8);
        return body.length > PREVIEW_LENGTH ? text + "..." : text;
    }
}
