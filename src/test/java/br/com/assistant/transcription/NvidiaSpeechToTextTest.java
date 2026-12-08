package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConverter;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NvidiaSpeechToTextTest {

    private static final AudioAttachment OGG =
            new AudioAttachment(new byte[] {1, 2, 3}, "audio/ogg; codecs=opus");

    private static final AudioAttachment WAV = new AudioAttachment(new byte[64], "audio/wav");

    private static final Duration SHORT = Duration.ofSeconds(5);

    /** Converte devolvendo um WAV qualquer, sem precisar de navegador. */
    private static final AudioConverter TO_WAV = source -> WAV;

    private HttpServer server;
    private String endpoint;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/audio/transcriptions";
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    /** Responde sempre o mesmo, guardando o que recebeu. */
    private void reply(int status, String body, AtomicReference<String> captured,
                       AtomicReference<String> auth) {
        server.createContext("/v1/audio/transcriptions", exchange -> {
            if (auth != null) {
                auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            }
            byte[] received = exchange.getRequestBody().readAllBytes();
            if (captured != null) {
                captured.set(new String(received, StandardCharsets.UTF_8));
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    private NvidiaSpeechToText provider() {
        return new NvidiaSpeechToText("chave-teste", endpoint, "pt-BR", TO_WAV, SHORT);
    }

    @Test
    void sendsTheAudioAndReadsTheText() {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        reply(200, "{\"text\":\"meu cpf e 529.982.247-25\"}", body, auth);

        assertEquals("meu cpf e 529.982.247-25", provider().transcribe(OGG));
        assertEquals("Bearer chave-teste", auth.get());
        assertTrue(body.get().contains("name=\"language\""));
        assertTrue(body.get().contains("pt-BR"));
        assertTrue(body.get().contains("name=\"file\""));
    }

    @Test
    void readsTheTranscriptFieldWhenThereIsNoText() {
        reply(200, "{\"results\":[{\"transcript\":\"bom dia\"}]}", null, null);

        assertEquals("bom dia", provider().transcribe(OGG));
    }

    @Test
    void convertsTheAudioBeforeSending() {
        AtomicInteger conversions = new AtomicInteger();
        AudioConverter counting = source -> {
            conversions.incrementAndGet();
            return WAV;
        };
        reply(200, "{\"text\":\"ok\"}", null, null);

        NvidiaSpeechToText nvidia =
                new NvidiaSpeechToText("chave-teste", endpoint, "pt-BR", counting, SHORT);
        nvidia.transcribe(OGG);

        assertEquals(1, conversions.get());
    }

    @Test
    void doesNotConvertAudioThatIsAlreadyWav() {
        AtomicInteger conversions = new AtomicInteger();
        AudioConverter counting = source -> {
            conversions.incrementAndGet();
            return WAV;
        };
        reply(200, "{\"text\":\"ok\"}", null, null);

        new NvidiaSpeechToText("chave-teste", endpoint, "pt-BR", counting, SHORT).transcribe(WAV);

        assertEquals(0, conversions.get());
    }

    @Test
    void treatsARefusedKeyAsPermanent() {
        reply(401, "{\"detail\":\"invalid key\"}", null, null);

        TranscriptionException e = assertThrows(TranscriptionException.class, () -> provider().transcribe(OGG));
        assertFalse(e.isRetryable());
        assertTrue(e.getMessage().contains("recusou a chave"));
    }

    @Test
    void treatsOverloadAsTemporary() {
        reply(429, "{\"detail\":\"too many requests\"}", null, null);

        TranscriptionException e = assertThrows(TranscriptionException.class, () -> provider().transcribe(OGG));
        assertTrue(e.isRetryable());
    }

    @Test
    void complainsWhenTheAnswerHasNoText() {
        reply(200, "{\"algo\":\"inesperado\"}", null, null);

        TranscriptionException e = assertThrows(TranscriptionException.class, () -> provider().transcribe(OGG));
        assertTrue(e.getMessage().contains("sem texto"));
    }

    @Test
    void refusesToStartWithoutAKey() {
        assertThrows(IllegalArgumentException.class,
                () -> new NvidiaSpeechToText("  ", endpoint, "pt-BR", TO_WAV, SHORT));
    }
}
