package br.com.assistant.company;

import br.com.assistant.bot.handler.CompanyBridgeHandler;
import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.messaging.MessagingGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanyBridgeTest {

    private static final String COMPANY = "558221269200";

    /** Canal falso: guarda [destino, texto]. */
    private static final class Recorder implements MessagingGateway {
        final List<String[]> sent = new ArrayList<>();

        @Override
        public void sendText(String to, String text) {
            sent.add(new String[] {to, text});
        }

        @Override
        public void sendAudio(String to, AudioAttachment audio) {
            sent.add(new String[] {to, "[áudio]"});
        }
    }

    @TempDir
    Path folder;

    private Recorder whatsapp;
    private Recorder telegram;
    private CompanyBridge bridge;

    @BeforeEach
    void setUp() {
        whatsapp = new Recorder();
        telegram = new Recorder();
        bridge = new CompanyBridge("Equatorial", COMPANY, whatsapp, telegram, folder.resolve("conversa.txt"));
    }

    private static IncomingMessage fromCompany(String text, boolean fromMe) {
        return new IncomingMessage("x" + text.hashCode(), COMPANY + "@c.us", COMPANY, "", text, fromMe, Instant.now());
    }

    private static IncomingMessage fromClient(String text) {
        return new IncomingMessage("tg-1", "42", "42", "Antonio", text, false, Instant.now());
    }

    @Test
    void relaysTheClientTextToTheCompanyAndTheAnswerBack() {
        bridge.send("42", "oi");
        bridge.onMessage(fromCompany("Olá! Sou a Clara. Digite 1 para segunda via.", false));

        assertEquals(COMPANY, whatsapp.sent.get(0)[0]);
        assertEquals("oi", whatsapp.sent.get(0)[1]);
        assertEquals("42", telegram.sent.get(0)[0]);
        assertEquals("🏢 *Equatorial*\nOlá! Sou a Clara. Digite 1 para segunda via.", telegram.sent.get(0)[1]);
    }

    @Test
    void doesNotRelayWhatWeSentOurselves() {
        bridge.send("42", "1");
        bridge.onMessage(fromCompany("1", false)); // balão nosso sem a marca de enviado
        bridge.onMessage(fromCompany("outra coisa", true));

        assertTrue(telegram.sent.isEmpty());
    }

    @Test
    void keepsQuietWhenNobodyAskedYet() {
        bridge.onMessage(fromCompany("Mensagem antiga", false));

        assertTrue(telegram.sent.isEmpty());
    }

    @Test
    void warnsAboutMessagesWithoutText() {
        bridge.send("42", "oi");
        bridge.onMessage(new IncomingMessage("b1", COMPANY + "@c.us", COMPANY, "", "", false, Instant.now()));

        assertTrue(telegram.sent.get(0)[1].contains("sem texto"), telegram.sent.get(0)[1]);
    }

    @Test
    void recordsTheWholeConversation() throws Exception {
        bridge.send("42", "oi");
        bridge.onMessage(fromCompany("Digite seu CPF", false));

        String transcript = Files.readString(folder.resolve("conversa.txt"), StandardCharsets.UTF_8);
        assertTrue(transcript.contains("Cliente -> Equatorial:\noi"), transcript);
        assertTrue(transcript.contains("Equatorial -> Cliente:\nDigite seu CPF"), transcript);
    }

    @Test
    void commandSendsWhatComesAfterIt() {
        CompanyBridgeHandler handler = new CompanyBridgeHandler(bridge, "/");

        assertTrue(handler.canHandle(fromClient("/Equatorial 1")));
        assertFalse(handler.canHandle(fromClient("/equatorialx")));
        assertFalse(handler.canHandle(fromClient("quero a segunda via da equatorial")));

        var reply = handler.reply(fromClient("/equatorial 1"));
        assertEquals("1", whatsapp.sent.get(0)[1]);
        assertTrue(reply.text().contains("Enviado"));
        assertEquals("", reply.spoken(), "o recibo não vira áudio");
    }

    @Test
    void commandAloneExplainsHowToUseIt() {
        String answer = new CompanyBridgeHandler(bridge, "/").handle(fromClient("/equatorial"));

        assertTrue(answer.contains("/equatorial oi"), answer);
        assertTrue(whatsapp.sent.isEmpty());
    }
}
