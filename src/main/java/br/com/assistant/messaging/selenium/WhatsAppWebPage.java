package br.com.assistant.messaging.selenium;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.WebDriverWait;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConversionException;
import br.com.assistant.messaging.AudioConverter;

import java.time.Duration;
import java.util.Base64;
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

    /** Campo de mensagem. Os seletores são tentados em ordem (o primeiro é o principal; os demais, reserva). */
    static final List<By> COMPOSE_BOX_SELECTORS = List.of(
            By.cssSelector("footer div[contenteditable='true']"),
            By.cssSelector("#main div[contenteditable='true'][role='textbox']"),
            By.cssSelector("#main div[contenteditable='true'][data-tab]"));

    private static final Duration CHAT_TIMEOUT = Duration.ofSeconds(60);

    /**
     * Lê os balões da conversa aberta. Devolve pares [data-id, texto].
     * Emojis são imagens no WhatsApp Web, então o texto alternativo (alt) é usado no lugar.
     */
    /**
     * Seletores (CSS) dos balões de mensagem, em ordem de preferência.
     * O primeiro que encontrar algum balão é usado.
     */
    static final List<String> BUBBLE_SELECTORS = List.of(
            "#main div[data-id]",
            "#main [data-id]",
            "[role='application'] [data-id]");

    /** Seletores (CSS) do texto dentro do balão, em ordem de preferência. */
    static final List<String> TEXT_SELECTORS = List.of(
            "span.selectable-text",
            ".copyable-text span[dir]",
            "[data-pre-plain-text] span",
            "span[dir='ltr']",
            "span[dir='auto']");

    /** Seletores (CSS) que identificam um balão de voz. Usa data-testid, que não muda com o idioma. */
    static final List<String> VOICE_SELECTORS = List.of(
            "[data-testid*='ptt']",
            "[data-icon*='ptt']",
            "[data-icon*='audio-play']",
            "button[aria-label*='voice' i]",
            "button[aria-label*='voz' i]");

    /**
     * Lê os balões da conversa aberta. Devolve tuplas [data-id, texto, enviadaPorMim, éVoz].
     * Emojis são imagens no WhatsApp Web, então o texto alternativo (alt) é usado no lugar.
     * arguments: [0] limite, [1] seletores de balão, [2] seletores de texto, [3] seletores de voz.
     */
    private static final String READ_MESSAGES_SCRIPT = """
            const limit = arguments[0];
            const bubbleSelectors = arguments[1];
            const textSelectors = arguments[2];
            const voiceSelectors = arguments[3];
            let bubbles = [];
            for (const selector of bubbleSelectors) {
              bubbles = [...document.querySelectorAll(selector)];
              if (bubbles.length) break;
            }
            const result = [];
            const seen = new Set();
            for (const bubble of bubbles) {
              const id = bubble.getAttribute('data-id');
              if (!id || seen.has(id) || bubble.parentElement.closest('[data-id]')) continue;
              seen.add(id);
              let span = null;
              for (const selector of textSelectors) {
                span = bubble.querySelector(selector);
                if (span) break;
              }
              let text = '';
              if (span) {
                const copy = span.cloneNode(true);
                copy.querySelectorAll('img[alt]').forEach(img => img.replaceWith(img.alt));
                text = copy.textContent;
              }
              let voiceProbe = false;
              for (const selector of voiceSelectors) {
                if (bubble.querySelector(selector)) { voiceProbe = true; break; }
              }
              // Em balões de voz, o "texto" costuma ser o horário ou a duração (ex.: "0:04").
              // Descarta esse ruído para não confundir o bot.
              if (voiceProbe) text = '';
              const out = id.startsWith('true_')
                || !!bubble.closest('.message-out')
                || !!bubble.querySelector('.message-out')
                || !!bubble.querySelector('[data-testid*="out"]');
              result.push([id, text, out, voiceProbe]);
            }
            return result.slice(-limit);
            """;

    /** HTML dos últimos balões e do rodapé da conversa, para conferir os seletores (modo diagnóstico). */
    private static final String DOM_DUMP_SCRIPT = """
            const count = arguments[0];
            const bubbleSelectors = arguments[1];
            let bubbles = [];
            for (const selector of bubbleSelectors) {
              bubbles = [...document.querySelectorAll(selector)]
                .filter(b => !b.parentElement.closest('[data-id]'));
              if (bubbles.length) break;
            }
            const footer = document.querySelector('#main footer') || document.querySelector('footer');
            const parts = bubbles.slice(-count).map((b, i) =>
              '<!-- balão ' + (i + 1) + ' -->\\n' + b.outerHTML);
            parts.push('<!-- footer -->\\n' + (footer ? footer.outerHTML : '(footer não encontrado)'));
            return parts.join('\\n\\n');
            """;

    /** Insere texto no campo de mensagem (aceita emojis, o que o sendKeys não aceita). */
    private static final String INSERT_TEXT_SCRIPT = """
            arguments[0].focus();
            document.execCommand('insertText', false, arguments[1]);
            """;

    /**
     * Ganchos que capturam o áudio por vários caminhos, porque o WhatsApp Web muda a forma
     * de montar a mídia entre versões:
     * blobs criados ({@code URL.createObjectURL}), elementos de mídia criados fora do documento
     * ({@code new Audio()}) e buffers decodificados pela Web Audio API.
     */
    private static final String INSTALL_BLOB_HOOK_SCRIPT = """
            if (!window.__assistantHook) {
              window.__assistantHook = true;
              window.__assistantBlobs = [];
              window.__assistantMedia = [];
              window.__assistantBuffers = [];

              const origCreate = URL.createObjectURL.bind(URL);
              URL.createObjectURL = function (obj) {
                const url = origCreate(obj);
                try {
                  window.__assistantBlobs.push({ url: url, type: (obj && obj.type) || '' });
                  if (window.__assistantBlobs.length > 50) window.__assistantBlobs.shift();
                } catch (e) { /* ignora */ }
                return url;
              };

              // new Audio(): o elemento nunca entra no documento, então querySelector não acha.
              const OrigAudio = window.Audio;
              if (OrigAudio) {
                const Wrapped = function (src) {
                  const el = new OrigAudio(src);
                  try {
                    window.__assistantMedia.push(el);
                    if (window.__assistantMedia.length > 30) window.__assistantMedia.shift();
                  } catch (e) { /* ignora */ }
                  return el;
                };
                Wrapped.prototype = OrigAudio.prototype;
                window.Audio = Wrapped;
              }

              // Qualquer elemento de mídia que receba um src.
              try {
                const desc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
                if (desc && desc.set) {
                  Object.defineProperty(HTMLMediaElement.prototype, 'src', {
                    configurable: true,
                    enumerable: desc.enumerable,
                    get: desc.get,
                    set: function (value) {
                      try {
                        if (window.__assistantMedia.indexOf(this) < 0) {
                          window.__assistantMedia.push(this);
                          if (window.__assistantMedia.length > 30) window.__assistantMedia.shift();
                        }
                      } catch (e) { /* ignora */ }
                      return desc.set.call(this, value);
                    }
                  });
                }
              } catch (e) { /* ignora */ }

              // Web Audio API: o ArrayBuffer recebido já é o arquivo de áudio codificado.
              try {
                const Ctx = window.AudioContext || window.webkitAudioContext;
                if (Ctx && Ctx.prototype && Ctx.prototype.decodeAudioData) {
                  const origDecode = Ctx.prototype.decodeAudioData;
                  Ctx.prototype.decodeAudioData = function (buffer, ok, err) {
                    try {
                      window.__assistantBuffers.push(buffer.slice(0));
                      if (window.__assistantBuffers.length > 10) window.__assistantBuffers.shift();
                    } catch (e) { /* ignora */ }
                    return origDecode.call(this, buffer, ok, err);
                  };
                }
              } catch (e) { /* ignora */ }
            }
            return true;
            """;

    /**
     * Baixa o áudio do balão. Devolve "<mime>|<base64>" ou "erro: <motivo>".
     *
     * Clica no botão de reproduzir e procura o arquivo em quatro lugares, nesta ordem:
     * elemento de mídia com src blob: (no documento ou capturado pelo gancho),
     * blob criado por createObjectURL, buffer decodificado pela Web Audio API,
     * ou link com href blob:.
     *
     * arguments: [0] data-id do balão, [1] seletores de voz, [2] timeout em ms, [3] callback.
     */
    private static final String DOWNLOAD_AUDIO_SCRIPT = """
            const dataId = arguments[0];
            const voiceSelectors = arguments[1];
            const timeoutMs = arguments[2];
            const done = arguments[3];

            const bubble = document.querySelector(`[data-id="${dataId}"]`);
            if (!bubble) { done('erro: balão não encontrado'); return; }

            const blobsBefore = (window.__assistantBlobs || []).length;
            const buffersBefore = (window.__assistantBuffers || []).length;
            const mediaBefore = new Set(window.__assistantMedia || []);
            const domAudiosBefore = new Set(document.querySelectorAll('audio'));

            // Botão de reproduzir: aria-label (pt/en) e, se falhar, o botão DENTRO do corpo do áudio.
            let btn = bubble.querySelector(
              'button[aria-label*="Play voice" i], button[aria-label*="Reproduzir" i],' +
              ' button[aria-label*="voz" i], button[aria-label*="voice" i],' +
              ' button[aria-label*="áudio" i], button[aria-label*="audio" i]');
            if (!btn) {
              for (const selector of voiceSelectors) {
                const el = bubble.querySelector(selector);
                if (!el) continue;
                // O botão fica DENTRO do corpo do áudio, não acima dele.
                btn = (el.tagName === 'BUTTON') ? el : (el.querySelector('button') || el.closest('button'));
                if (btn) break;
              }
            }
            if (!btn) { btn = bubble.querySelector('button'); }
            if (!btn) { done('erro: botão de reproduzir não encontrado'); return; }

            btn.click();
            setTimeout(() => { try { btn.click(); } catch (e) { /* ignora */ } }, 400);

            const toBase64 = (buf) => {
              const bytes = new Uint8Array(buf);
              let bin = '';
              const chunk = 0x8000;
              for (let i = 0; i < bytes.length; i += chunk) {
                bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
              }
              return btoa(bin);
            };

            const findSource = () => {
              const inBubble = bubble.querySelector('audio');
              if (inBubble && inBubble.src && inBubble.src.startsWith('blob:')) {
                return { src: inBubble.src, el: inBubble };
              }
              for (const a of document.querySelectorAll('audio')) {
                if (!domAudiosBefore.has(a) && a.src && a.src.startsWith('blob:')) {
                  return { src: a.src, el: a };
                }
              }
              for (const el of (window.__assistantMedia || [])) {
                if (el.src && el.src.startsWith('blob:')) { return { src: el.src, el: el }; }
              }
              const blobs = window.__assistantBlobs || [];
              for (let i = blobs.length - 1; i >= blobsBefore; i--) {
                const type = blobs[i].type || '';
                if (!type || type.indexOf('audio') >= 0 || type.indexOf('octet-stream') >= 0) {
                  return { src: blobs[i].url, el: null };
                }
              }
              const buffers = window.__assistantBuffers || [];
              if (buffers.length > buffersBefore) {
                return { buffer: buffers[buffers.length - 1] };
              }
              const link = bubble.querySelector('a[href^="blob:"]');
              if (link) { return { src: link.href, el: null }; }
              return null;
            };

            const start = Date.now();
            const tick = () => {
              const found = findSource();
              if (found) {
                if (found.buffer) {
                  try { done('audio/ogg|' + toBase64(found.buffer)); }
                  catch (e) { done('erro: falha ao converter o buffer (' + e.message + ')'); }
                  return;
                }
                if (found.el) { try { found.el.pause(); found.el.currentTime = 0; } catch (e) {} }
                fetch(found.src).then(r => {
                  const mime = r.headers.get('Content-Type') || 'audio/ogg';
                  return r.blob().then(blob => {
                    const reader = new FileReader();
                    reader.onloadend = () => {
                      const dataUrl = reader.result || '';
                      const comma = dataUrl.indexOf(',');
                      const type = (blob.type && blob.type.indexOf('audio') >= 0) ? blob.type : mime;
                      done(type + '|' + (comma >= 0 ? dataUrl.substring(comma + 1) : ''));
                    };
                    reader.onerror = () => done('erro: falha ao ler o blob');
                    reader.readAsDataURL(blob);
                  });
                }).catch(err => done('erro: fetch do blob falhou (' + err.message + ')'));
                return;
              }
              if (Date.now() - start > timeoutMs) {
                done('erro: tempo esgotado'
                  + ' [audios no DOM=' + document.querySelectorAll('audio').length
                  + ', media capturada=' + ((window.__assistantMedia || []).length - mediaBefore.size)
                  + ', blobs novos=' + ((window.__assistantBlobs || []).length - blobsBefore)
                  + ', buffers novos=' + ((window.__assistantBuffers || []).length - buffersBefore)
                  + ', gancho=' + (window.__assistantHook ? 'sim' : 'não')
                  + ', botao=' + (btn.getAttribute('aria-label') || btn.tagName) + ']');
                return;
              }
              setTimeout(tick, 150);
            };
            setTimeout(tick, 500);
            """;

    /**
     * Converte um áudio qualquer em WAV PCM 16 bits, 16 kHz, mono, usando a Web Audio API
     * do próprio navegador. É assim que o OGG/Opus do WhatsApp vira um formato que o Java lê:
     * o Chrome já sabe decodificar Opus, então não é preciso nenhuma biblioteca extra.
     *
     * arguments: [0] áudio de entrada em base64, [1] taxa de amostragem desejada, [2] callback.
     * Devolve o WAV em base64, ou "erro: <motivo>".
     */
    private static final String CONVERT_TO_WAV_SCRIPT = """
            const inputBase64 = arguments[0];
            const targetRate = arguments[1];
            const done = arguments[2];

            const toBytes = (b64) => {
              const bin = atob(b64);
              const out = new Uint8Array(bin.length);
              for (let i = 0; i < bin.length; i++) { out[i] = bin.charCodeAt(i); }
              return out;
            };

            const toBase64 = (buf) => {
              const bytes = new Uint8Array(buf);
              let bin = '';
              const chunk = 0x8000;
              for (let i = 0; i < bytes.length; i += chunk) {
                bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
              }
              return btoa(bin);
            };

            // Deixa o áudio no mesmo volume sempre: áudio baixo é a maior causa de palavra
            // trocada no reconhecimento. Puxa o pico para 0.95 e nunca abaixa o volume.
            const normalize = (samples) => {
              let peak = 0;
              for (let i = 0; i < samples.length; i++) {
                const value = Math.abs(samples[i]);
                if (value > peak) { peak = value; }
              }
              // Pico muito baixo é silêncio ou chiado: amplificar só aumentaria o ruído.
              if (peak < 0.005 || peak >= 0.95) { return samples; }
              const gain = Math.min(0.95 / peak, 8);
              const out = new Float32Array(samples.length);
              for (let i = 0; i < samples.length; i++) { out[i] = samples[i] * gain; }
              return out;
            };

            // Monta o arquivo WAV: cabeçalho de 44 bytes + amostras de 16 bits.
            const toWav = (samples, rate) => {
              const buffer = new ArrayBuffer(44 + samples.length * 2);
              const view = new DataView(buffer);
              const writeText = (offset, text) => {
                for (let i = 0; i < text.length; i++) { view.setUint8(offset + i, text.charCodeAt(i)); }
              };
              writeText(0, 'RIFF');
              view.setUint32(4, 36 + samples.length * 2, true);
              writeText(8, 'WAVE');
              writeText(12, 'fmt ');
              view.setUint32(16, 16, true);          // tamanho do bloco fmt
              view.setUint16(20, 1, true);           // 1 = PCM sem compressão
              view.setUint16(22, 1, true);           // mono
              view.setUint32(24, rate, true);
              view.setUint32(28, rate * 2, true);    // bytes por segundo
              view.setUint16(32, 2, true);           // bytes por amostra
              view.setUint16(34, 16, true);          // bits por amostra
              writeText(36, 'data');
              view.setUint32(40, samples.length * 2, true);
              let offset = 44;
              for (let i = 0; i < samples.length; i++) {
                // de -1.0..1.0 para inteiro de 16 bits
                const s = Math.max(-1, Math.min(1, samples[i]));
                view.setInt16(offset, s < 0 ? s * 0x8000 : s * 0x7FFF, true);
                offset += 2;
              }
              return buffer;
            };

            try {
              const Ctx = window.AudioContext || window.webkitAudioContext;
              const OfflineCtx = window.OfflineAudioContext || window.webkitOfflineAudioContext;
              if (!Ctx || !OfflineCtx) { done('erro: navegador sem Web Audio API'); return; }

              const bytes = toBytes(inputBase64);
              const ctx = new Ctx();
              ctx.decodeAudioData(bytes.buffer, (decoded) => {
                try {
                  // Reamostra para a taxa desejada e junta os canais em um só (mono).
                  const frames = Math.max(Math.ceil(decoded.duration * targetRate), 1);
                  const offline = new OfflineCtx(1, frames, targetRate);
                  const source = offline.createBufferSource();
                  source.buffer = decoded;
                  source.connect(offline.destination);
                  source.start(0);
                  offline.startRendering().then((rendered) => {
                    try {
                      done(toBase64(toWav(normalize(rendered.getChannelData(0)), targetRate)));
                    } catch (e) { done('erro: falha ao montar o WAV (' + e.message + ')'); }
                    try { ctx.close(); } catch (e) { /* ignora */ }
                  }).catch((e) => done('erro: falha ao reamostrar (' + e.message + ')'));
                } catch (e) { done('erro: falha ao preparar a reamostragem (' + e.message + ')'); }
              }, (e) => done('erro: o navegador não conseguiu decodificar o áudio'
                             + ((e && e.message) ? ' (' + e.message + ')' : '')));
            } catch (e) { done('erro: ' + e.message); }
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
        new WebDriverWait(driver, CHAT_TIMEOUT).until(d -> findComposeBox().filter(WebElement::isDisplayed).isPresent());
    }

    /** Primeiro campo de mensagem encontrado, tentando os seletores em ordem. */
    private Optional<WebElement> findComposeBox() {
        for (By selector : COMPOSE_BOX_SELECTORS) {
            List<WebElement> found = driver.findElements(selector);
            if (!found.isEmpty()) {
                return Optional.of(found.get(0));
            }
        }
        return Optional.empty();
    }

    /** HTML dos últimos {@code count} balões e do rodapé da conversa aberta. */
    String dumpConversationHtml(int count) {
        Object html = ((JavascriptExecutor) driver).executeScript(DOM_DUMP_SCRIPT, count, BUBBLE_SELECTORS);
        return html == null ? "" : html.toString();
    }

    /** Últimas mensagens da conversa aberta, da mais antiga para a mais nova. */
    List<WebMessage> readLastMessages(int limit) {
        Object raw = ((JavascriptExecutor) driver).executeScript(READ_MESSAGES_SCRIPT, limit,
                BUBBLE_SELECTORS, TEXT_SELECTORS, VOICE_SELECTORS);
        List<WebMessage> messages = new ArrayList<>();
        if (raw instanceof List<?> rows) {
            for (Object row : rows) {
                if (row instanceof List<?> tuple && tuple.size() >= 2) {
                    boolean out = tuple.size() >= 3 && Boolean.TRUE.equals(tuple.get(2));
                    boolean voice = tuple.size() >= 4 && Boolean.TRUE.equals(tuple.get(3));
                    messages.add(new WebMessage(String.valueOf(tuple.get(0)),
                            String.valueOf(tuple.get(1)), out, voice, null));
                }
            }
        }
        return messages;
    }

    /**
     * Resultado do download de um áudio: o arquivo, ou o motivo da falha.
     *
     * @param audio arquivo baixado, ou null se falhou
     * @param error motivo da falha, ou null se deu certo
     */
    record AudioDownload(AudioAttachment audio, String error) {

        static AudioDownload ok(AudioAttachment audio) {
            return new AudioDownload(audio, null);
        }

        static AudioDownload failed(String reason) {
            return new AudioDownload(null, reason);
        }

        boolean succeeded() {
            return audio != null;
        }
    }

    /** Instala o gancho que captura os blobs criados pela página. Pode ser chamado várias vezes. */
    void installBlobHook() {
        ((JavascriptExecutor) driver).executeScript(INSTALL_BLOB_HOOK_SCRIPT);
    }

    /**
     * Baixa o áudio do balão {@code dataId}.
     *
     * @param timeout tempo máximo de espera pelo blob
     */
    AudioDownload downloadAudio(String dataId, Duration timeout) {
        installBlobHook(); // garante o gancho mesmo se a página tiver recarregado
        long timeoutMs = Math.max(timeout.toMillis(), 1_000);
        driver.manage().timeouts().scriptTimeout(timeout.plusSeconds(10));

        Object result = ((JavascriptExecutor) driver).executeAsyncScript(DOWNLOAD_AUDIO_SCRIPT,
                dataId, VOICE_SELECTORS, timeoutMs);

        if (!(result instanceof String s) || s.isBlank()) {
            return AudioDownload.failed("o script não devolveu nada");
        }
        if (s.startsWith("erro:")) {
            return AudioDownload.failed(s.substring("erro:".length()).strip());
        }
        int pipe = s.indexOf('|');
        if (pipe < 0) {
            return AudioDownload.failed("resposta do script em formato inesperado");
        }
        String mime = s.substring(0, pipe);
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(s.substring(pipe + 1));
        } catch (IllegalArgumentException e) {
            return AudioDownload.failed("base64 inválido");
        }
        if (bytes.length == 0) {
            return AudioDownload.failed("arquivo vazio");
        }
        return AudioDownload.ok(new AudioAttachment(bytes, mime));
    }

    /**
     * Converte o áudio para WAV 16 kHz mono usando a Web Audio API do navegador.
     *
     * @throws AudioConversionException se o navegador não conseguir decodificar o áudio
     */
    AudioAttachment convertToWav(AudioAttachment source, Duration timeout) {
        driver.manage().timeouts().scriptTimeout(timeout);
        String input = Base64.getEncoder().encodeToString(source.data());

        Object result;
        try {
            result = ((JavascriptExecutor) driver).executeAsyncScript(CONVERT_TO_WAV_SCRIPT,
                    input, AudioConverter.SAMPLE_RATE);
        } catch (WebDriverException e) {
            throw new AudioConversionException("falha ao conversar com o navegador: " + e.getMessage(), e);
        }

        if (!(result instanceof String s) || s.isBlank()) {
            throw new AudioConversionException("o navegador não devolveu nada");
        }
        if (s.startsWith("erro:")) {
            throw new AudioConversionException(s.substring("erro:".length()).strip());
        }
        byte[] wav;
        try {
            wav = Base64.getDecoder().decode(s);
        } catch (IllegalArgumentException e) {
            throw new AudioConversionException("o navegador devolveu base64 inválido", e);
        }
        if (wav.length <= WAV_HEADER_SIZE) {
            throw new AudioConversionException("o WAV veio vazio");
        }
        return new AudioAttachment(wav, "audio/wav");
    }

    /** Tamanho do cabeçalho de um WAV PCM simples. */
    static final int WAV_HEADER_SIZE = 44;

    /** Digita e envia a mensagem na conversa aberta. Quebras de linha viram Shift+Enter. */
    void send(String text) {
        WebElement box = findComposeBox()
                .orElseThrow(() -> new NoSuchElementException("Campo de mensagem não encontrado"));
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
