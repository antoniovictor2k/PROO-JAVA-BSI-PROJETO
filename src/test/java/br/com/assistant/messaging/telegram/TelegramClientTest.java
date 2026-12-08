package br.com.assistant.messaging.telegram;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConverter;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessagingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Testa o cliente contra um servidor local que imita a API do Telegram. */
class TelegramClientTest {

    private static final String TOKEN = "123:segredo";
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Pedido recebido pelo servidor falso. */
    private record Call(String method, String body) { }

    private HttpServer server;
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    /** Resposta do servidor: recebe o método e o corpo e devolve o JSON. */
    private volatile BiFunction<String, String, String> responder = (method, body) -> ok("true");

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            byte[] answer;
            if (path.startsWith("/file/bot" + TOKEN + "/")) {
                answer = "OggS-audio".getBytes(StandardCharsets.UTF_8);
            } else {
                String method = path.substring(path.lastIndexOf('/') + 1);
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
                calls.add(new Call(method, body));
                answer = responder.apply(method, body).getBytes(StandardCharsets.UTF_8);
            }
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String api() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String ok(String result) {
        return "{\"ok\":true,\"result\":" + result + "}";
    }

    private List<Call> callsTo(String method) {
        return calls.stream().filter(c -> c.method().equals(method)).toList();
    }

    @Test
    void sendsFormattedText() throws Exception {
        new TelegramClient(TOKEN, api(), null).sendText("42", "Conta da *Equatorial*");

        JsonNode sent = JSON.readTree(callsTo("sendMessage").get(0).body());
        assertEquals("42", sent.path("chat_id").asText());
        assertEquals("Conta da *Equatorial*", sent.path("text").asText());
        assertEquals("Markdown", sent.path("parse_mode").asText());
    }

    @Test
    void fallsBackToPlainTextWhenTheFormattingIsRejected() throws Exception {
        responder = (method, body) -> body.contains("parse_mode")
                ? "{\"ok\":false,\"description\":\"Bad Request: can't parse entities\"}"
                : ok("{}");

        new TelegramClient(TOKEN, api(), null).sendText("42", "texto com * solto");

        List<Call> sent = callsTo("sendMessage");
        assertEquals(2, sent.size());
        assertFalse(JSON.readTree(sent.get(1).body()).has("parse_mode"));
    }

    @Test
    void sendsOggAsAVoiceMessage() {
        new TelegramClient(TOKEN, api(), null)
                .sendAudio("42", new AudioAttachment("OggS".getBytes(StandardCharsets.UTF_8), "audio/ogg"));

        String body = callsTo("sendVoice").get(0).body();
        assertTrue(body.contains("name=\"chat_id\"\r\n\r\n42"), body);
        assertTrue(body.contains("name=\"voice\"; filename=\"resposta.ogg\""), body);
        assertEquals(1, callsTo("sendChatAction").size(), "mostra \"gravando áudio\" antes");
    }

    @Test
    void convertsTheGeneratedWavBeforeSending() {
        AudioConverter converter = new AudioConverter() {
            @Override
            public AudioAttachment toWav16kMono(AudioAttachment source) {
                return source;
            }

            @Override
            public AudioAttachment toOggOpus(AudioAttachment source) {
                return new AudioAttachment("OggS-convertido".getBytes(StandardCharsets.UTF_8), "audio/ogg");
            }
        };

        new TelegramClient(TOKEN, api(), converter)
                .sendAudio("42", new AudioAttachment(new byte[] {1, 2}, "audio/wav"));

        assertTrue(callsTo("sendVoice").get(0).body().contains("OggS-convertido"));
    }

    @Test
    void sendsTheWavAsAFileWhenItCannotConvert() {
        new TelegramClient(TOKEN, api(), null)
                .sendAudio("42", new AudioAttachment(new byte[] {1, 2}, "audio/wav"));

        assertTrue(callsTo("sendVoice").isEmpty());
        assertEquals(1, callsTo("sendDocument").size());
    }

    @Test
    void readsATextMessage() throws Exception {
        IncomingMessage message = new TelegramClient(TOKEN, api(), null).toIncoming(JSON.readTree("""
                {"message_id":7,"date":1700000000,"chat":{"id":42},"from":{"first_name":"Antonio"},
                 "text":"quero a segunda via"}"""));

        assertEquals("tg-42-7", message.id());
        assertEquals("42", message.contactNumber());
        assertEquals("Antonio", message.senderName());
        assertEquals("quero a segunda via", message.text());
        assertFalse(message.fromMe());
        assertFalse(message.voice());
    }

    @Test
    void downloadsAVoiceMessage() throws Exception {
        responder = (method, body) -> method.equals("getFile")
                ? ok("{\"file_path\":\"voice/file_1.oga\"}")
                : ok("true");

        IncomingMessage message = new TelegramClient(TOKEN, api(), null).toIncoming(JSON.readTree("""
                {"message_id":8,"date":1700000000,"chat":{"id":42},"from":{"first_name":"Antonio"},
                 "voice":{"file_id":"abc","mime_type":"audio/ogg","duration":2}}"""));

        assertTrue(message.voice());
        assertArrayEquals("OggS-audio".getBytes(StandardCharsets.UTF_8), message.audio().orElseThrow().data());
        assertTrue(callsTo("getFile").get(0).body().contains("abc"));
    }

    @Test
    void ignoresStickersAndPhotos() throws Exception {
        assertNull(new TelegramClient(TOKEN, api(), null).toIncoming(JSON.readTree("""
                {"message_id":9,"date":1700000000,"chat":{"id":42},"sticker":{"file_id":"x"}}""")));
    }

    @Test
    void deliversOnlyWhatArrivesAfterStarting() throws Exception {
        CountDownLatch delivered = new CountDownLatch(1);
        List<IncomingMessage> received = new CopyOnWriteArrayList<>();
        TelegramClient client = new TelegramClient(TOKEN, api(), null);
        responder = (method, body) -> switch (method) {
            case "getMe" -> ok("{\"username\":\"tonhao_bot\"}");
            case "getUpdates" -> body.contains("\"offset\":-1")
                    ? ok("[{\"update_id\":5,\"message\":{\"message_id\":1,\"chat\":{\"id\":42},\"text\":\"antiga\"}}]")
                    : body.contains("\"offset\":6")
                            ? ok("[{\"update_id\":6,\"message\":{\"message_id\":2,\"date\":1700000000,"
                                    + "\"chat\":{\"id\":42},\"text\":\"nova\"}}]")
                            : ok("[]");
            default -> ok("true");
        };

        Thread loop = new Thread(() -> client.run(message -> {
            received.add(message);
            delivered.countDown();
            client.stop();
        }));
        loop.start();

        assertTrue(delivered.await(10, TimeUnit.SECONDS));
        loop.join(10_000);
        assertEquals(1, received.size());
        assertEquals("nova", received.get(0).text());
    }

    @Test
    void explainsAWrongTokenWithoutShowingIt() {
        responder = (method, body) -> "{\"ok\":false,\"error_code\":401,\"description\":\"Unauthorized\"}";

        MessagingException e = assertThrows(MessagingException.class,
                () -> new TelegramClient(TOKEN, api(), null).botUsername());
        assertFalse(e.getMessage().contains("segredo"), e.getMessage());
    }
}
