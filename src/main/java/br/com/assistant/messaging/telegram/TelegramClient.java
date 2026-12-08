package br.com.assistant.messaging.telegram;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConversionException;
import br.com.assistant.messaging.AudioConverter;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessageListener;
import br.com.assistant.messaging.MessagingException;
import br.com.assistant.messaging.MessagingGateway;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Conversa com os clientes pelo Telegram, pela API oficial de bots (padrão Adapter).
 *
 * Recebe as mensagens por long polling ({@code getUpdates}): a chamada fica aberta até chegar
 * algo, então a resposta começa na hora, sem navegador. Texto vai por {@code sendMessage}, com
 * negrito e itálico; o áudio vai por {@code sendVoice}, como mensagem de voz de verdade.
 *
 * <p>Cada conversa é atendida na sua própria fila: dois clientes falando ao mesmo tempo não
 * esperam um pelo outro, e as mensagens de um mesmo cliente seguem na ordem.
 */
public class TelegramClient implements MessagingGateway {

    private static final Logger log = LoggerFactory.getLogger(TelegramClient.class);

    public static final String DEFAULT_API = "https://api.telegram.org";

    /** Tempo que o Telegram segura o getUpdates aberto esperando mensagem nova. */
    private static final int LONG_POLL_SECONDS = 25;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(3);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final String token;
    private final String api;
    private final AudioConverter converter;
    private final Map<String, ExecutorService> chats = new ConcurrentHashMap<>();
    private volatile boolean running = true;
    private long offset;

    /**
     * @param token     token do bot, dado pelo @BotFather
     * @param api       endereço da API (outro só nos testes)
     * @param converter converte a voz gerada (WAV) em OGG/Opus; null manda o WAV como arquivo
     */
    public TelegramClient(String token, String api, AudioConverter converter) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Token do Telegram é obrigatório");
        }
        this.token = token.strip();
        this.api = (api == null || api.isBlank()) ? DEFAULT_API : api.replaceAll("/+$", "");
        this.converter = converter;
    }

    /** Confere o token e devolve o @usuário do bot. */
    public String botUsername() {
        JsonNode me = call("getMe", json.createObjectNode());
        return me.path("username").asText("");
    }

    /** Lê as mensagens novas e entrega ao ouvinte até {@link #stop()}. */
    public void run(MessageListener listener) {
        log.info("Telegram conectado como @{}. Mande uma mensagem para o bot.", botUsername());
        skipBacklog();
        while (running) {
            try {
                ObjectNode params = json.createObjectNode();
                params.put("offset", offset);
                params.put("timeout", LONG_POLL_SECONDS);
                params.putArray("allowed_updates").add("message");
                for (JsonNode update : call("getUpdates", params)) {
                    offset = update.path("update_id").asLong() + 1;
                    JsonNode message = update.path("message");
                    if (!message.isMissingNode()) {
                        dispatch(message, listener);
                    }
                }
            } catch (MessagingException e) {
                if (!running) {
                    break;
                }
                log.warn("Falha ao ler o Telegram (tentando de novo): {}", e.getMessage());
                sleep(RETRY_DELAY);
            }
        }
        chats.values().forEach(ExecutorService::shutdown);
    }

    public void stop() {
        running = false;
    }

    /**
     * O Telegram guarda por um dia o que chegou com o bot desligado. Como no WhatsApp, só vale
     * o que chegar a partir de agora: responder pedidos antigos confundiria o cliente.
     */
    private void skipBacklog() {
        ObjectNode params = json.createObjectNode();
        params.put("offset", -1);
        params.put("timeout", 0);
        JsonNode last = call("getUpdates", params);
        if (last.size() > 0) {
            offset = last.get(last.size() - 1).path("update_id").asLong() + 1;
            log.info("Mensagens antigas do Telegram ignoradas (só respondo o que chegar a partir de agora)");
        }
    }

    /** Põe a mensagem na fila da conversa dela. */
    private void dispatch(JsonNode message, MessageListener listener) {
        String chatId = message.path("chat").path("id").asText();
        chats.computeIfAbsent(chatId, id -> Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "telegram-" + id);
            thread.setDaemon(true);
            return thread;
        })).execute(() -> {
            try {
                IncomingMessage incoming = toIncoming(message);
                if (incoming != null) {
                    listener.onMessage(incoming);
                }
            } catch (RuntimeException e) {
                log.error("Falha ao tratar a mensagem do Telegram na conversa {}: {}", chatId, e.getMessage(), e);
            }
        });
    }

    /** Converte a mensagem do Telegram; null quando não é texto nem áudio. */
    IncomingMessage toIncoming(JsonNode message) {
        String chatId = message.path("chat").path("id").asText();
        String id = "tg-" + chatId + "-" + message.path("message_id").asText();
        String name = message.path("from").path("first_name").asText("");
        Instant when = Instant.ofEpochSecond(message.path("date").asLong(Instant.now().getEpochSecond()));

        JsonNode voice = message.has("voice") ? message.get("voice") : message.get("audio");
        if (voice != null) {
            sendChatAction(chatId, "record_voice");
            AudioAttachment audio = download(voice);
            log.info("Telegram: áudio de {} (conversa {}), {} bytes", name, chatId,
                    audio == null ? 0 : audio.data().length);
            return new IncomingMessage(id, chatId, chatId, name, "", false, when, true, audio);
        }
        String text = message.path("text").asText("");
        if (text.isBlank()) {
            return null;
        }
        sendChatAction(chatId, "typing");
        log.info("Telegram: mensagem de {} (conversa {}): \"{}\"", name, chatId, text);
        return new IncomingMessage(id, chatId, chatId, name, text, false, when);
    }

    /** Baixa o arquivo de áudio; null se não der (a conversa avisa que não ouviu). */
    private AudioAttachment download(JsonNode voice) {
        try {
            ObjectNode params = json.createObjectNode();
            params.put("file_id", voice.path("file_id").asText());
            String path = call("getFile", params).path("file_path").asText();
            HttpRequest request = HttpRequest.newBuilder(URI.create(api + "/file/bot" + token + "/" + path))
                    .timeout(REQUEST_TIMEOUT).GET().build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                log.warn("Telegram: download do áudio respondeu HTTP {}", response.statusCode());
                return null;
            }
            return new AudioAttachment(response.body(), voice.path("mime_type").asText("audio/ogg"));
        } catch (IOException | MessagingException e) {
            log.warn("Telegram: não consegui baixar o áudio: {}", hideToken(e.getMessage()));
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * Envia o texto com negrito e itálico ({@code *assim*} e {@code _assim_}, o mesmo jeito do
     * WhatsApp). Se o Telegram recusar a formatação, manda o texto puro.
     */
    @Override
    public void sendText(String chatId, String text) {
        ObjectNode params = json.createObjectNode();
        params.put("chat_id", chatId);
        params.put("text", text);
        params.put("parse_mode", "Markdown");
        try {
            call("sendMessage", params);
        } catch (MessagingException e) {
            if (!e.getMessage().contains("parse")) {
                throw e;
            }
            log.debug("Telegram recusou a formatação; enviando sem: {}", e.getMessage());
            params.remove("parse_mode");
            call("sendMessage", params);
        }
        log.info("Telegram: mensagem enviada para a conversa {}", chatId);
    }

    /** Envia como mensagem de voz; se não der para converter, manda o arquivo. */
    @Override
    public void sendAudio(String chatId, AudioAttachment audio) {
        long started = System.nanoTime();
        sendChatAction(chatId, "record_voice");
        AudioAttachment voice = asOgg(audio);
        boolean isVoice = "audio/ogg".equals(voice.baseMimeType());
        upload(isVoice ? "sendVoice" : "sendDocument", isVoice ? "voice" : "document", chatId, voice);
        log.info("Telegram: áudio enviado para a conversa {} em {} ms", chatId,
                (System.nanoTime() - started) / 1_000_000);
    }

    private AudioAttachment asOgg(AudioAttachment audio) {
        if ("audio/ogg".equals(audio.baseMimeType()) || converter == null) {
            return audio;
        }
        try {
            return converter.toOggOpus(audio);
        } catch (AudioConversionException e) {
            log.warn("Não consegui converter a voz para OGG ({}); vai como arquivo", e.getMessage());
            return audio;
        }
    }

    /** Avisa o cliente que o bot está "digitando" ou "gravando áudio". Falha aqui não importa. */
    private void sendChatAction(String chatId, String action) {
        try {
            ObjectNode params = json.createObjectNode();
            params.put("chat_id", chatId);
            params.put("action", action);
            call("sendChatAction", params);
        } catch (MessagingException e) {
            log.debug("Telegram: sendChatAction falhou: {}", e.getMessage());
        }
    }

    /** Chama um método da API com JSON e devolve o campo {@code result}. */
    JsonNode call(String method, ObjectNode params) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(api + "/bot" + token + "/" + method))
                .timeout(REQUEST_TIMEOUT.plusSeconds(LONG_POLL_SECONDS))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(params.toString(), StandardCharsets.UTF_8))
                .build();
        return send(method, request);
    }

    /** Envia um arquivo (multipart): sendVoice ou sendDocument. */
    private void upload(String method, String field, String chatId, AudioAttachment audio) {
        String boundary = "----tonhao-" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        try {
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"chat_id\"\r\n\r\n"
                    + chatId + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field
                    + "\"; filename=\"resposta." + audio.fileExtension() + "\"\r\nContent-Type: "
                    + audio.baseMimeType() + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(audio.data());
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new MessagingException("Falha ao montar o envio do áudio", e);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(api + "/bot" + token + "/" + method))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        send(method, request);
    }

    private JsonNode send(String method, HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = json.readTree(response.body());
            if (response.statusCode() == 401) {
                throw new MessagingException("o Telegram recusou o token (HTTP 401). Confira telegram.bot-token"
                        + " no config.properties");
            }
            if (!root.path("ok").asBoolean(false)) {
                throw new MessagingException("Telegram " + method + " respondeu HTTP " + response.statusCode()
                        + ": " + root.path("description").asText(""));
            }
            return root.path("result");
        } catch (IOException e) {
            throw new MessagingException("falha de rede ao chamar o Telegram (" + method + "): "
                    + hideToken(e.getMessage()), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running = false;
            throw new MessagingException("leitura do Telegram interrompida", e);
        }
    }

    /** O token vai no endereço: nunca pode aparecer no log. */
    private String hideToken(String text) {
        return text == null ? "" : text.replace(token, "***");
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
