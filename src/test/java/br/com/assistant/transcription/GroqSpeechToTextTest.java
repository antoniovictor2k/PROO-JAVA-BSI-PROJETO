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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroqSpeechToTextTest {

    private static final AudioAttachment AUDIO = new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg");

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
    void sendsMultipartRequestAndReadsText() {
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedContentType = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();
        server.createContext("/openai/v1/audio/transcriptions", exchange -> {
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
            byte[] body = exchange.getRequestBody().readAllBytes();
            capturedBody.set(new String(body, StandardCharsets.UTF_8));
            String response = "{\"text\":\"quero minha segunda via da Equatorial\"}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });

        GroqSpeechToText groq = new GroqSpeechToText(
                "chave-teste", "whisper-large-v3-turbo", baseUrl + "/openai/v1", Duration.ofSeconds(5));

        String text = groq.transcribe(AUDIO);

        assertEquals("quero minha segunda via da Equatorial", text);
        assertEquals("Bearer chave-teste", capturedAuth.get());
        assertTrue(capturedContentType.get().startsWith("multipart/form-data"));
        assertTrue(capturedBody.get().contains("name=\"model\""));
        assertTrue(capturedBody.get().contains("whisper-large-v3-turbo"));
        assertTrue(capturedBody.get().contains("name=\"language\""));
        assertTrue(capturedBody.get().contains("\r\npt\r\n"));
        assertTrue(capturedBody.get().contains("filename=\"audio.ogg\""));
    }

    @Test
    void marksHttp500AsRetryable() {
        server.createContext("/openai/v1/audio/transcriptions", exchange -> {
            byte[] msg = "oops".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, msg.length);
            exchange.getResponseBody().write(msg);
            exchange.close();
        });

        GroqSpeechToText groq = new GroqSpeechToText(
                "x", "whisper-large-v3-turbo", baseUrl + "/openai/v1", Duration.ofSeconds(5));

        TranscriptionException thrown = assertThrows(TranscriptionException.class,
                () -> groq.transcribe(AUDIO));
        assertTrue(thrown.isRetryable());
    }

    @Test
    void marksHttp401AsNotRetryable() {
        server.createContext("/openai/v1/audio/transcriptions", exchange -> {
            byte[] msg = "unauthorized".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, msg.length);
            exchange.getResponseBody().write(msg);
            exchange.close();
        });

        GroqSpeechToText groq = new GroqSpeechToText(
                "x", "whisper-large-v3-turbo", baseUrl + "/openai/v1", Duration.ofSeconds(5));

        TranscriptionException thrown = assertThrows(TranscriptionException.class,
                () -> groq.transcribe(AUDIO));
        assertTrue(!thrown.isRetryable());
    }
}
