package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AzureTextToSpeechTest {

    private static final Duration SHORT = Duration.ofSeconds(5);

    /** Começo de um arquivo OGG: só o suficiente para o provedor reconhecer o formato. */
    private static final byte[] FAKE_OGG = ogg();

    private static byte[] ogg() {
        byte[] bytes = new byte[64];
        System.arraycopy("OggS".getBytes(StandardCharsets.US_ASCII), 0, bytes, 0, 4);
        return bytes;
    }

    private HttpServer server;
    private String endpoint;

    /** Cabeçalhos e corpo que o servidor falso recebeu. */
    private final AtomicReference<String> key = new AtomicReference<>();
    private final AtomicReference<String> format = new AtomicReference<>();
    private final AtomicReference<String> contentType = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/cognitiveservices/v1";
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private void reply(int status, byte[] answer) {
        server.createContext("/cognitiveservices/v1", exchange -> {
            key.set(exchange.getRequestHeaders().getFirst("Ocp-Apim-Subscription-Key"));
            format.set(exchange.getRequestHeaders().getFirst("X-Microsoft-OutputFormat"));
            contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(status, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
    }

    private AzureTextToSpeech voice() {
        return new AzureTextToSpeech("chave-teste", endpoint, AzureTextToSpeech.DEFAULT_VOICE, SHORT);
    }

    @Test
    void asksForTheAntonioVoiceInWhatsAppFormat() {
        reply(200, FAKE_OGG);

        AudioAttachment audio = voice().synthesize("Você disse: oi, boa noite!");

        assertEquals("audio/ogg", audio.baseMimeType());
        assertEquals("ogg", audio.fileExtension());
        assertEquals("chave-teste", key.get());
        assertEquals("ogg-24khz-16bit-mono-opus", format.get());
        assertTrue(contentType.get().startsWith("application/ssml+xml"));
        assertTrue(body.get().contains("<voice name='pt-BR-AntonioNeural'>"));
        assertTrue(body.get().contains("Você disse: oi, boa noite!"));
    }

    @Test
    void escapesCharactersThatWouldBreakTheXml() {
        String ssml = AzureTextToSpeech.ssml("Tom & Jerry <3 \"aspas\" e 'apóstrofo'", "pt-BR-AntonioNeural");

        assertTrue(ssml.contains("Tom &amp; Jerry &lt;3 &quot;aspas&quot; e &apos;apóstrofo&apos;"));
        assertFalse(ssml.contains("Tom & Jerry"));
    }

    @Test
    void buildsTheAddressFromTheRegion() {
        assertEquals("https://brazilsouth.tts.speech.microsoft.com/cognitiveservices/v1",
                AzureTextToSpeech.endpointFor("brazilsouth"));
        assertEquals("https://eastus.tts.speech.microsoft.com/cognitiveservices/v1",
                AzureTextToSpeech.endpointFor(" EastUS "));
        assertEquals("https://brazilsouth.tts.speech.microsoft.com/cognitiveservices/v1",
                AzureTextToSpeech.endpointFor(""));
    }

    @Test
    void explainsARefusedKey() {
        reply(401, new byte[0]);

        SpeechSynthesisException e = assertThrows(SpeechSynthesisException.class,
                () -> voice().synthesize("oi"));
        assertTrue(e.getMessage().contains("recusou a chave"));
        assertTrue(e.getMessage().contains("azure.speech-region"),
                "chave certa na região errada também dá 401: a mensagem tem que citar a região");
    }

    @Test
    void explainsTheMonthlyQuota() {
        reply(429, new byte[0]);

        SpeechSynthesisException e = assertThrows(SpeechSynthesisException.class,
                () -> voice().synthesize("oi"));
        assertTrue(e.getMessage().contains("429"));
    }

    @Test
    void complainsWhenTheAnswerIsNotAudio() {
        reply(200, "<html>erro</html>".getBytes(StandardCharsets.UTF_8));

        SpeechSynthesisException e = assertThrows(SpeechSynthesisException.class,
                () -> voice().synthesize("oi"));
        assertTrue(e.getMessage().contains("não devolveu um arquivo de áudio"));
    }

    @Test
    void refusesEmptyTextAndMissingKey() {
        assertThrows(SpeechSynthesisException.class, () -> voice().synthesize(" "));
        assertThrows(IllegalArgumentException.class,
                () -> new AzureTextToSpeech("", "brazilsouth", null));
    }
}
