package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeminiSpeechToTextTest {

    private static final AudioAttachment AUDIO = new AudioAttachment(new byte[] {10, 20, 30}, "audio/ogg");

    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsBase64AudioAndReadsResponse() {
        AtomicReference<String> capturedPath = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();
        server.createContext("/v1beta/models/gemini-3.8-flash:generateContent", exchange -> {
            capturedPath.set(exchange.getRequestURI().toString());
            byte[] body = exchange.getRequestBody().readAllBytes();
            capturedBody.set(new String(body, StandardCharsets.UTF_8));
            String response = """
                    {"candidates":[{"content":{"parts":[{"text":"quero minha segunda via"}]}}]}
                    """;
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });

        GeminiSpeechToText gemini = new GeminiSpeechToText(
                "chave-teste", "gemini-3.8-flash", baseUrl + "/v1beta", Duration.ofSeconds(5));

        String text = gemini.transcribe(AUDIO);

        assertEquals("quero minha segunda via", text);
        assertTrue(capturedPath.get().contains("key=chave-teste"));
        String expectedBase64 = Base64.getEncoder().encodeToString(AUDIO.data());
        assertTrue(capturedBody.get().contains(expectedBase64), "corpo deve conter o áudio em base64");
        assertTrue(capturedBody.get().contains("audio/ogg"), "corpo deve conter o mime");
        assertTrue(capturedBody.get().contains("Transcreva este áudio em português"),
                "corpo deve conter o prompt em português");
    }

    @Test
    void marksHttp429AsRetryable() {
        server.createContext("/v1beta/models/gemini-3.8-flash:generateContent", exchange -> {
            byte[] msg = "quota".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(429, msg.length);
            exchange.getResponseBody().write(msg);
            exchange.close();
        });

        GeminiSpeechToText gemini = new GeminiSpeechToText(
                "x", "gemini-3.8-flash", baseUrl + "/v1beta", Duration.ofSeconds(5));

        TranscriptionException thrown = assertThrows(TranscriptionException.class,
                () -> gemini.transcribe(AUDIO));
        assertTrue(thrown.isRetryable());
    }

    @Test
    void marksHttp400AsNotRetryable() {
        server.createContext("/v1beta/models/gemini-3.8-flash:generateContent", exchange -> {
            byte[] msg = "bad".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(400, msg.length);
            exchange.getResponseBody().write(msg);
            exchange.close();
        });

        GeminiSpeechToText gemini = new GeminiSpeechToText(
                "x", "gemini-3.8-flash", baseUrl + "/v1beta", Duration.ofSeconds(5));

        TranscriptionException thrown = assertThrows(TranscriptionException.class,
                () -> gemini.transcribe(AUDIO));
        assertTrue(!thrown.isRetryable());
    }
}
