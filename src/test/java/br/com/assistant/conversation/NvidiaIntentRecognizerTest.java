package br.com.assistant.conversation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NvidiaIntentRecognizerTest {

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    /** Servidor local que responde sempre o mesmo e guarda o último pedido. */
    private String serve(int status, String body, AtomicReference<String> received) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions";
    }

    private static String reply(String content) throws IOException {
        ObjectMapper json = new ObjectMapper();
        var root = json.createObjectNode();
        root.putArray("choices").addObject().putObject("message").put("content", content);
        return json.writeValueAsString(root);
    }

    @Test
    void understandsAGarbledRequest() throws Exception {
        AtomicReference<String> received = new AtomicReference<>();
        String url = serve(200, reply("{\"intent\":\"SECOND_COPY\",\"company\":\"equatorio\",\"cpf\":null,"
                + "\"corrected\":\"quero a segunda via da Equatorial\"}"), received);

        Understanding u = new NvidiaIntentRecognizer("chave", url, "modelo-x", Duration.ofSeconds(5))
                .understand("quero a segunda vida da equatorio", "nenhum pedido em andamento");

        assertEquals(Intent.SECOND_COPY, u.intent());
        assertEquals("Equatorial", u.company());
        assertNull(u.cpf());
        assertEquals("nvidia", u.source());

        JsonNode sent = new ObjectMapper().readTree(received.get());
        assertEquals("modelo-x", sent.path("model").asText());
        assertTrue(sent.path("messages").path(0).path("content").asText().contains("nenhum pedido em andamento"));
        assertEquals("quero a segunda vida da equatorio", sent.path("messages").path(1).path("content").asText());
    }

    @Test
    void acceptsJsonWrappedInText() throws Exception {
        String url = serve(200, reply("Claro! ```json\n{\"intent\":\"provide_data\",\"cpf\":\"529.982.247-25\"}\n```"),
                new AtomicReference<>());

        Understanding u = new NvidiaIntentRecognizer("chave", url, null, Duration.ofSeconds(5))
                .understand("52998224725", "");

        assertEquals(Intent.PROVIDE_DATA, u.intent());
        assertEquals("52998224725", u.cpf());
    }

    @Test
    void unknownIntentNameBecomesUnknown() throws Exception {
        String url = serve(200, reply("{\"intent\":\"ORDER_PIZZA\"}"), new AtomicReference<>());

        assertEquals(Intent.UNKNOWN, new NvidiaIntentRecognizer("chave", url, null, Duration.ofSeconds(5))
                .understand("quero pizza", "").intent());
    }

    @Test
    void explainsAnUnavailableModel() throws Exception {
        String url = serve(410, "{\"title\":\"Gone\"}", new AtomicReference<>());

        IntentRecognitionException e = assertThrows(IntentRecognitionException.class,
                () -> new NvidiaIntentRecognizer("chave", url, "velho", Duration.ofSeconds(5)).understand("oi", ""));
        assertTrue(e.getMessage().contains("ai.model"), e.getMessage());
    }

    @Test
    void failsWhenThereIsNoJson() throws Exception {
        String url = serve(200, reply("não sei"), new AtomicReference<>());

        assertThrows(IntentRecognitionException.class,
                () -> new NvidiaIntentRecognizer("chave", url, null, Duration.ofSeconds(5)).understand("oi", ""));
    }
}
