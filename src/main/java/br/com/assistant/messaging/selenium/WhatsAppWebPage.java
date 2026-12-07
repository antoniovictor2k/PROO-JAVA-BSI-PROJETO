package br.com.assistant.messaging.selenium;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Representa a página do WhatsApp Web (padrão Page Object).
 * Todos os seletores do site ficam aqui: se o WhatsApp mudar o layout,
 * só esta classe precisa de ajuste.
 */
class WhatsAppWebPage {

    static final String DEFAULT_URL = "https://web.whatsapp.com";

    // Seletores do WhatsApp Web
    private static final By CHAT_LIST = By.id("pane-side");
    private static final By QR_CONTAINER = By.cssSelector("div[data-ref]");
    private static final By QR_CANVAS = By.cssSelector("div[data-ref] canvas, canvas[aria-label]");
    private static final By COMPOSE_BOX = By.cssSelector("footer div[contenteditable='true']");

    private static final Duration CHAT_TIMEOUT = Duration.ofSeconds(60);

    /**
     * Lê os balões da conversa aberta. Devolve pares [data-id, texto].
     * Emojis são imagens no WhatsApp Web, então o texto alternativo (alt) é usado no lugar.
     */
    private static final String READ_MESSAGES_SCRIPT = """
            const limit = arguments[0];
            const result = [];
            const seen = new Set();
            for (const bubble of document.querySelectorAll('#main div[data-id]')) {
              const id = bubble.getAttribute('data-id');
              if (!id || seen.has(id) || bubble.parentElement.closest('[data-id]')) continue;
              seen.add(id);
              const span = bubble.querySelector('span.selectable-text');
              let text = '';
              if (span) {
                const copy = span.cloneNode(true);
                copy.querySelectorAll('img[alt]').forEach(img => img.replaceWith(img.alt));
                text = copy.textContent;
              }
              const out = id.startsWith('true_')
                || !!bubble.closest('.message-out')
                || !!bubble.querySelector('.message-out');
              result.push([id, text, out]);
            }
            return result.slice(-limit);
            """;

    /** Insere texto no campo de mensagem (aceita emojis, o que o sendKeys não aceita). */
    private static final String INSERT_TEXT_SCRIPT = """
            arguments[0].focus();
            document.execCommand('insertText', false, arguments[1]);
            """;

    private final WebDriver driver;
    private final String baseUrl;

    WhatsAppWebPage(WebDriver driver) {
        this(driver, DEFAULT_URL);
    }

    /** Permite apontar para outra URL (usado nos testes com uma página falsa). */
    WhatsAppWebPage(WebDriver driver, String baseUrl) {
        this.driver = driver;
        this.baseUrl = baseUrl;
    }

    void open() {
        driver.get(baseUrl);
    }

    boolean isLoggedIn() {
        return !driver.findElements(CHAT_LIST).isEmpty();
    }

    /**
     * Conteúdo do QR Code exibido na tela de login, se houver.
     * Primeiro tenta o atributo data-ref; se não existir, lê a imagem do canvas.
     */
    Optional<String> readQrCode() {
        for (WebElement container : driver.findElements(QR_CONTAINER)) {
            String ref = container.getAttribute("data-ref");
            if (ref != null && !ref.isBlank()) {
                return Optional.of(ref);
            }
        }
        for (WebElement canvas : driver.findElements(QR_CANVAS)) {
            Optional<String> decoded = QrCodeTerminal.decode(canvas.getScreenshotAs(OutputType.BYTES));
            if (decoded.isPresent()) {
                return decoded;
            }
        }
        return Optional.empty();
    }

    /** Abre a conversa com o número (55 + DDD + número) e espera o campo de mensagem aparecer. */
    void openChat(String number) {
        driver.get(baseUrl + "/send?phone=" + number);
        new WebDriverWait(driver, CHAT_TIMEOUT).until(ExpectedConditions.elementToBeClickable(COMPOSE_BOX));
    }

    /** Últimas mensagens da conversa aberta, da mais antiga para a mais nova. */
    List<WebMessage> readLastMessages(int limit) {
        Object raw = ((JavascriptExecutor) driver).executeScript(READ_MESSAGES_SCRIPT, limit);
        List<WebMessage> messages = new ArrayList<>();
        if (raw instanceof List<?> rows) {
            for (Object row : rows) {
                if (row instanceof List<?> pair && pair.size() >= 2) {
                    boolean out = pair.size() >= 3 && Boolean.TRUE.equals(pair.get(2));
                    messages.add(new WebMessage(String.valueOf(pair.get(0)), String.valueOf(pair.get(1)), out));
                }
            }
        }
        return messages;
    }

    /** Digita e envia a mensagem na conversa aberta. Quebras de linha viram Shift+Enter. */
    void send(String text) {
        WebElement box = driver.findElement(COMPOSE_BOX);
        box.click();

        String[] lines = text.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                new Actions(driver).keyDown(Keys.SHIFT).sendKeys(Keys.ENTER).keyUp(Keys.SHIFT).perform();
            }
            if (!lines[i].isEmpty()) {
                ((JavascriptExecutor) driver).executeScript(INSERT_TEXT_SCRIPT, box, lines[i]);
            }
        }
        box.sendKeys(Keys.ENTER);
    }
}
