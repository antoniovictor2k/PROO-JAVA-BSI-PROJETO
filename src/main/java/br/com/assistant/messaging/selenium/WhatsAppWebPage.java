package br.com.assistant.messaging.selenium;

import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConversionException;
import br.com.assistant.messaging.AudioConverter;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Representa a página do WhatsApp Web (padrão Page Object).
 * Todos os seletores do site ficam aqui: se o WhatsApp mudar o layout,
 * só esta classe precisa de ajuste.
 */
class WhatsAppWebPage {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebPage.class);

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
     * Botão de anexo do rodapé. O rótulo segue o idioma do WhatsApp, então os dois idiomas
     * são procurados; os seletores com ícone são de versões anteriores do site.
     */
    private static final List<By> ATTACH_BUTTON_SELECTORS = List.of(
            By.cssSelector("#main button[aria-label='Attach']"),
            By.cssSelector("#main button[aria-label='Anexar']"),
            By.cssSelector("button[aria-label='Attach'][aria-haspopup='menu']"),
            By.cssSelector("button[aria-label='Anexar'][aria-haspopup='menu']"),
            By.cssSelector("footer span[data-icon='plus-rounded']"),
            By.cssSelector("footer span[data-icon='attach-menu-plus']"),
            By.cssSelector("footer span[data-icon='clip']"));

    /**
     * Itens do menu de anexo para um áudio que o WhatsApp toca, em ordem de preferência e já
     * sem acento: "Áudio" manda com player; "Documento" é a reserva, que aceita qualquer arquivo.
     */
    static final List<String> AUDIO_MENU_LABELS = List.of("audio", "document", "documento");

    /** Itens do menu para um arquivo que o WhatsApp não aceita como áudio (WAV, por exemplo). */
    static final List<String> DOCUMENT_MENU_LABELS = List.of("document", "documento");

    /**
     * Formatos que o WhatsApp aceita pelo item "Áudio". WAV fica de fora: escolhido por esse
     * item, ele é descartado em silêncio, sem pré-visualização nem mensagem de erro.
     */
    private static final List<String> PLAYABLE_EXTENSIONS = List.of("ogg", "opus", "mp3", "m4a", "aac", "amr");

    /** Campo de arquivo capturado pelo gancho de {@link #CAPTURE_FILE_INPUT_SCRIPT}. */
    private static final By CAPTURED_FILE_INPUT = By.cssSelector("input[type='file'][data-bot-file]");

    /** Botão que confirma o envio depois que o arquivo aparece na pré-visualização. */
    private static final List<By> SEND_FILE_SELECTORS = List.of(
            By.cssSelector("span[data-icon='send']"),
            By.cssSelector("span[data-icon='wds-ic-send-filled']"),
            By.cssSelector("div[role='button'][aria-label='Enviar']"),
            By.cssSelector("button[aria-label='Enviar']"),
            By.cssSelector("div[role='button'][aria-label='Send']"),
            By.cssSelector("button[aria-label='Send']"),
            // Formato atual da pré-visualização: o rótulo traz a contagem ("Send 1 selected").
            By.cssSelector("[role='button'][aria-label^='Send ']"),
            By.cssSelector("button[aria-label^='Send ']"),
            By.cssSelector("[role='button'][aria-label^='Enviar ']"),
            By.cssSelector("button[aria-label^='Enviar ']"),
            By.cssSelector("span[data-icon*='send']"));

    /** Quanto esperar o menu abrir e o WhatsApp pedir o arquivo. */
    private static final Duration MENU_TIMEOUT = Duration.ofSeconds(8);

    /** Quanto esperar a pré-visualização abrir depois de escolher o arquivo. */
    private static final Duration PREVIEW_TIMEOUT = Duration.ofSeconds(15);


    /**
     * Quanto esperar o balão do áudio aparecer depois de clicar em enviar. O clique já mandou
     * o áudio: o balão só demora enquanto o upload termina, e esperar por ele travaria a
     * leitura das mensagens. Passado esse tempo, quem chamou cuida de reconhecer o balão.
     */
    private static final Duration QUICK_POLL = Duration.ofMillis(100);

    private static final Duration SENT_BUBBLE_TIMEOUT = Duration.ofSeconds(1);

    /**
     * Gancho que impede a janela "Abrir arquivo" de abrir e guarda o campo que pediu por ela.
     *
     * O WhatsApp Web novo só cria o campo de arquivo no clique do item do menu de anexo e,
     * em seguida, chama {@code click()} (ou {@code showPicker()}) nele para abrir a janela do
     * sistema operacional, que o Selenium não controla. Com o gancho armado, essa chamada não
     * abre janela nenhuma: o campo recebe a marca {@code data-bot-file} e fica na página para
     * o Selenium entregar o caminho com {@code sendKeys}, como uma pessoa escolhendo o arquivo.
     *
     * <p>O gancho só age enquanto o bot está enviando ({@code __botCaptureFileInput}); fora
     * disso, quem usa a mesma janela do navegador escolhe arquivos normalmente.
     */
    private static final String CAPTURE_FILE_INPUT_SCRIPT = """
            if (!window.__botFileInputHooked) {
              window.__botFileInputHooked = true;
              const capture = (input) => {
                document.querySelectorAll('input[data-bot-file]')
                    .forEach((old) => old.removeAttribute('data-bot-file'));
                input.setAttribute('data-bot-file', '1');
                if (!input.isConnected) {
                  input.style.display = 'none';
                  document.body.appendChild(input);
                }
                window.__botCaptureFileInput = false;
              };
              const wrap = (method) => {
                const original = HTMLInputElement.prototype[method];
                if (!original) { return; }
                HTMLInputElement.prototype[method] = function () {
                  if (this.type === 'file' && window.__botCaptureFileInput) {
                    capture(this);
                    return;
                  }
                  return original.apply(this, arguments);
                };
              };
              wrap('click');
              wrap('showPicker');
            }
            document.querySelectorAll('input[data-bot-file]')
                .forEach((old) => old.removeAttribute('data-bot-file'));
            window.__botCaptureFileInput = arguments[0];
            """;

    /**
     * Procura o item do menu de anexo pelo texto, na ordem de preferência recebida.
     *
     * Compara só elementos "folha" (sem filhos), sem acento e em minúsculas, ignorando os
     * balões da conversa e a lista de conversas, para uma mensagem com o texto "Áudio" não ser
     * confundida com o menu. Devolve o elemento, ou um texto com os itens visíveis encontrados.
     */
    private static final String FIND_MENU_ITEM_SCRIPT = """
            const wanted = arguments[0];
            const normalize = (text) => (text || '').normalize('NFD')
                .replace(/[\\u0300-\\u036f]/g, '').trim().toLowerCase();
            const visible = (el) => {
              const box = el.getBoundingClientRect();
              return box.width > 0 && box.height > 0;
            };
            const leaves = Array.from(document.querySelectorAll('span, div, li, button'))
                .filter((el) => el.childElementCount === 0 && visible(el)
                    && !el.closest('[data-id]') && !el.closest('#pane-side'));
            for (const label of wanted) {
              const found = leaves.find((el) => normalize(el.textContent) === label);
              if (found) {
                return found.closest('li, [role="menuitem"], [role="button"], button') || found;
              }
            }
            const menu = document.querySelector('[role="menu"], [role="application"] ul');
            const texts = menu
                ? Array.from(menu.querySelectorAll('*'))
                    .filter((el) => el.childElementCount === 0 && el.textContent.trim())
                    .map((el) => el.textContent.trim())
                : [];
            return 'itens visíveis no menu: ' + (texts.length ? texts.join(' | ') : 'nenhum (menu não abriu)');
            """;

    /**
     * Rótulos dos botões visíveis e textos de aviso na tela (como "tipo de arquivo não
     * suportado"), para o log de erro mostrar o que o WhatsApp está exibindo.
     */
    private static final String VISIBLE_BUTTONS_SCRIPT = """
            const visible = (el) => {
              const box = el.getBoundingClientRect();
              return box.width > 0 && box.height > 0;
            };
            const labels = new Set();
            document.querySelectorAll('button[aria-label], [role="button"][aria-label]').forEach((el) => {
              if (visible(el)) { labels.add(el.getAttribute('aria-label')); }
            });
            const alerts = new Set();
            document.querySelectorAll('[role="alert"], [role="status"], [aria-live]').forEach((el) => {
              const text = (el.innerText || '').trim();
              if (text && visible(el)) { alerts.add(text.replace(/\\s+/g, ' ').slice(0, 120)); }
            });
            return Array.from(labels).slice(0, 40).join(' | ')
                + (alerts.size ? ' || Avisos na tela: ' + Array.from(alerts).join(' | ') : '');
            """;

    /**
     * Codifica um áudio em Opus pelo próprio navegador (API WebCodecs) e devolve os pacotes.
     *
     * Recebe o arquivo em Base64 e devolve um array de pacotes em Base64, ou "erro: motivo".
     * O som é decodificado já a 48 kHz, a taxa nativa do Opus, e entregue ao codificador em
     * blocos de 100 ms. Os pacotes saem soltos, sem contêiner: quem chama os embala em OGG.
     */
    private static final String ENCODE_OPUS_SCRIPT = """
            const [base64, bitrate, done] = arguments;
            (async () => {
              if (typeof AudioEncoder === 'undefined') {
                return done('erro: este navegador não tem a API WebCodecs (AudioEncoder)');
              }
              const config = { codec: 'opus', sampleRate: 48000, numberOfChannels: 1, bitrate: bitrate };
              const support = await AudioEncoder.isConfigSupported(config);
              if (!support.supported) {
                return done('erro: o navegador não codifica Opus');
              }

              const binary = atob(base64);
              const bytes = new Uint8Array(binary.length);
              for (let i = 0; i < binary.length; i++) { bytes[i] = binary.charCodeAt(i); }
              // O OfflineAudioContext decodifica já convertendo para a taxa dele: 48 kHz.
              const sound = await new OfflineAudioContext(1, 1, 48000).decodeAudioData(bytes.buffer);
              const pcm = sound.getChannelData(0);

              const packets = [];
              let failure = null;
              const encoder = new AudioEncoder({
                output: (chunk) => {
                  const data = new Uint8Array(chunk.byteLength);
                  chunk.copyTo(data);
                  let text = '';
                  for (let i = 0; i < data.length; i++) { text += String.fromCharCode(data[i]); }
                  packets.push(btoa(text));
                },
                error: (e) => { failure = e; },
              });
              encoder.configure(config);

              const block = 4800; // 100 ms a 48 kHz
              for (let start = 0; start < pcm.length; start += block) {
                const piece = pcm.slice(start, Math.min(start + block, pcm.length));
                const frame = new AudioData({
                  format: 'f32', sampleRate: 48000, numberOfChannels: 1,
                  numberOfFrames: piece.length, timestamp: Math.round(start / 48000 * 1e6), data: piece,
                });
                encoder.encode(frame);
                frame.close();
              }
              await encoder.flush();
              encoder.close();
              if (failure) { return done('erro: o codificador falhou (' + failure.message + ')'); }
              if (!packets.length) { return done('erro: o codificador não gerou nada'); }
              done(packets);
            })().catch((e) => done('erro: ' + e.message));
            """;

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
              // Botões e listas de opções que robôs de atendimento mandam junto com o texto.
              if (!voiceProbe) {
                const options = [];
                bubble.querySelectorAll('[role="button"], button').forEach((el) => {
                  const label = (el.innerText || '').trim();
                  // Botões que abrem link externo ("Saiba mais") não são opções de resposta.
                  const link = el.closest('a') || el.querySelector('a, [data-icon*="external" i], [data-icon*="link" i]')
                      || /saiba mais|acesse|abrir|ver site|link/i.test(label);
                  if (label && !link && label.length <= 60 && !/^\\d{1,2}:\\d{2}$/.test(label)
                      && !(span && span.contains(el)) && !options.includes(label)) options.push(label);
                });
                if (options.length) text = (text ? text + '\\n' : '') + 'Opções: ' + options.map(o => '[' + o + ']').join(' ');
              }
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
            // Áudio recém-chegado às vezes ainda não baixou e ignora o primeiro clique:
            // clica de novo a cada 3 segundos até o arquivo aparecer.
            let lastClick = Date.now();

            const toBase64 = (buf) => {
              const bytes = new Uint8Array(buf);
              let bin = '';
              const chunk = 0x8000;
              for (let i = 0; i < bytes.length; i += chunk) {
                bin += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
              }
              return btoa(bin);
            };

            // Endereços que já falharam (blob revogado): não tenta de novo.
            const failed = new Set();
            const usable = (src) => src && src.startsWith('blob:') && !failed.has(src);

            const findSource = () => {
              const inBubble = bubble.querySelector('audio');
              if (inBubble && usable(inBubble.src)) {
                return { src: inBubble.src, el: inBubble };
              }
              for (const a of document.querySelectorAll('audio')) {
                if (!domAudiosBefore.has(a) && usable(a.src)) {
                  return { src: a.src, el: a };
                }
              }
              // Só mídia criada depois do clique: as antigas (como o áudio que o próprio bot
              // acabou de enviar) apontam para blobs já revogados.
              for (const el of (window.__assistantMedia || [])) {
                if (!mediaBefore.has(el) && usable(el.src)) { return { src: el.src, el: el }; }
              }
              const blobs = window.__assistantBlobs || [];
              for (let i = blobs.length - 1; i >= blobsBefore; i--) {
                const type = blobs[i].type || '';
                if (usable(blobs[i].url)
                    && (!type || type.indexOf('audio') >= 0 || type.indexOf('octet-stream') >= 0)) {
                  return { src: blobs[i].url, el: null };
                }
              }
              const buffers = window.__assistantBuffers || [];
              if (buffers.length > buffersBefore) {
                return { buffer: buffers[buffers.length - 1] };
              }
              const link = bubble.querySelector('a[href^="blob:"]');
              if (link && usable(link.href)) { return { src: link.href, el: null }; }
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
                }).catch(err => {
                  // Blob revogado: marca e continua procurando até o tempo acabar.
                  failed.add(found.src);
                  if (Date.now() - start > timeoutMs) {
                    done('erro: fetch do blob falhou (' + err.message + ')');
                  } else {
                    setTimeout(tick, 150);
                  }
                });
                return;
              }
              if (Date.now() - lastClick > 3000) {
                lastClick = Date.now();
                try { btn.click(); } catch (e) { /* ignora */ }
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
            setTimeout(tick, 200);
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

    /** Toca no botão com esse texto, procurando das últimas mensagens para trás. */
    boolean clickOption(String label) {
        Object clicked = ((JavascriptExecutor) driver).executeScript(CLICK_OPTION_SCRIPT, label, BUBBLE_SELECTORS);
        return Boolean.TRUE.equals(clicked);
    }

    private static final String CLICK_OPTION_SCRIPT = """
            const wanted = arguments[0].trim().toLowerCase();
            // Nunca toca em botão que abre link externo.
            const isLink = (el) => !!(el.closest('a')
                || el.querySelector('a, [data-icon*="external" i], [data-icon*="link" i]')
                || /saiba mais|acesse|abrir|ver site|link/i.test(el.innerText || ''));
            if (/saiba mais|acesse|abrir|ver site|link/i.test(wanted)) return false;
            let bubbles = [];
            for (const selector of arguments[1]) {
              bubbles = [...document.querySelectorAll(selector)];
              if (bubbles.length) break;
            }
            for (const bubble of bubbles.slice(-6).reverse()) {
              for (const el of bubble.querySelectorAll('[role="button"], button')) {
                if (!isLink(el) && (el.innerText || '').trim().toLowerCase() === wanted) { el.click(); return true; }
              }
            }
            // Alguns botões ficam logo abaixo do balão, fora dele: procura no fim da conversa.
            const all = [...document.querySelectorAll('#main [role="button"], #main button')].reverse();
            for (const el of all.slice(0, 40)) {
              if (!isLink(el) && (el.innerText || '').trim().toLowerCase() === wanted) { el.click(); return true; }
            }
            return false;
            """;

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
     * Codifica o áudio em Opus pelo navegador e devolve os pacotes, prontos para virar OGG.
     *
     * @throws AudioConversionException se o navegador não conseguir codificar
     */
    List<byte[]> encodeOpus(AudioAttachment source, int bitrate, Duration timeout) {
        driver.manage().timeouts().scriptTimeout(timeout);
        String input = Base64.getEncoder().encodeToString(source.data());

        Object result;
        try {
            result = ((JavascriptExecutor) driver).executeAsyncScript(ENCODE_OPUS_SCRIPT, input, bitrate);
        } catch (WebDriverException e) {
            throw new AudioConversionException("falha ao conversar com o navegador: " + e.getMessage(), e);
        }
        if (result instanceof String s) {
            throw new AudioConversionException(s.startsWith("erro:") ? s.substring(5).strip() : s);
        }
        if (!(result instanceof List<?> encoded) || encoded.isEmpty()) {
            throw new AudioConversionException("o navegador não devolveu nenhum pacote Opus");
        }
        List<byte[]> packets = new ArrayList<>(encoded.size());
        for (Object packet : encoded) {
            packets.add(Base64.getDecoder().decode(String.valueOf(packet)));
        }
        return packets;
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

    /**
     * Envia um arquivo de áudio na conversa aberta, pelo menu de anexo, como uma pessoa faria.
     *
     * Passos: arma o gancho que segura a janela "Abrir arquivo", abre o menu de anexo, clica
     * em "Áudio" (ou "Documento"), entrega o caminho ao campo capturado, confirma a
     * pré-visualização e espera o balão novo aparecer na conversa.
     *
     * @return {@code data-id} dos balões que o envio criou, para quem lê a conversa não
     *         tratar o próprio áudio do bot como mensagem nova
     */
    Set<String> sendAudioFile(Path file) {
        Set<String> before = bubbleIds();
        JavascriptExecutor js = (JavascriptExecutor) driver;
        js.executeScript(CAPTURE_FILE_INPUT_SCRIPT, true);
        try {
            openAttachMenu();
            clickMenuItem(menuLabelsFor(file));
            WebElement input = waitForCapturedInput();
            input.sendKeys(file.toAbsolutePath().toString());
            log.info("Envio de áudio: arquivo entregue ao WhatsApp Web");
            return confirmAndWait(before);
        } catch (WebDriverException e) {
            closeMenus();
            throw e;
        } finally {
            js.executeScript(CAPTURE_FILE_INPUT_SCRIPT, false);
        }
    }

    /** Item do menu que serve para o arquivo: "Áudio" para o que o WhatsApp toca, "Documento" para o resto. */
    static List<String> menuLabelsFor(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        String extension = name.substring(name.lastIndexOf('.') + 1);
        return PLAYABLE_EXTENSIONS.contains(extension) ? AUDIO_MENU_LABELS : DOCUMENT_MENU_LABELS;
    }

    private void openAttachMenu() {
        WebElement button = firstDisplayed(ATTACH_BUTTON_SELECTORS)
                .orElseThrow(() -> new NoSuchElementException(
                        "Botão de anexo não encontrado. Botões visíveis: " + visibleButtons()));
        button.click();
    }

    private void clickMenuItem(List<String> labels) {
        Object[] found = new Object[1];
        try {
            quickWait(MENU_TIMEOUT).until(d -> {
                found[0] = ((JavascriptExecutor) d).executeScript(FIND_MENU_ITEM_SCRIPT, labels);
                return found[0] instanceof WebElement;
            });
        } catch (TimeoutException e) {
            throw new TimeoutException("O menu de anexo não tem nenhum destes itens: " + labels
                    + " (" + found[0] + ")", e);
        }
        WebElement item = (WebElement) found[0];
        log.info("Envio de áudio: escolhendo \"{}\" no menu de anexo", item.getText().strip());
        item.click();
    }

    private WebElement waitForCapturedInput() {
        try {
            return quickWait(MENU_TIMEOUT)
                    .until(d -> d.findElements(CAPTURED_FILE_INPUT).stream().findFirst().orElse(null));
        } catch (TimeoutException e) {
            throw new TimeoutException("Cliquei no item do menu, mas o WhatsApp Web não pediu o"
                    + " arquivo. Botões visíveis: " + visibleButtons(), e);
        }
    }

    /**
     * Confirma o envio e devolve os balões criados.
     *
     * Espera o que vier primeiro: a pré-visualização (clica em enviar) ou o balão já na
     * conversa (o WhatsApp mandou direto, sem pré-visualização). Se nada disso aparecer e
     * nenhum seletor achar o botão, aperta Enter, que também envia na pré-visualização: o
     * envio não fica refém do nome de um botão.
     */
    @SuppressWarnings("unchecked")
    private Set<String> confirmAndWait(Set<String> before) {
        Object outcome;
        try {
            outcome = quickWait(PREVIEW_TIMEOUT).until(d -> {
                Optional<WebElement> send = firstDisplayed(SEND_FILE_SELECTORS);
                if (send.isPresent()) {
                    return send.get();
                }
                Set<String> created = createdSince(before);
                return created.isEmpty() ? null : created;
            });
        } catch (TimeoutException e) {
            log.info("Envio de áudio: botão de enviar não reconhecido, apertando Enter."
                    + " Botões visíveis: {}", visibleButtons());
            new Actions(driver).sendKeys(Keys.ENTER).perform();
            return waitForNewOutgoing(before);
        }
        if (outcome instanceof WebElement send) {
            send.click();
            return waitForNewOutgoing(before);
        }
        log.info("Envio de áudio: o WhatsApp enviou direto, sem pré-visualização");
        return (Set<String>) outcome;
    }

    private Set<String> createdSince(Set<String> before) {
        Set<String> created = new LinkedHashSet<>(bubbleIds());
        created.removeAll(before);
        return created;
    }

    /** Espera aparecer na conversa um balão enviado que não existia antes do envio. */
    private Set<String> waitForNewOutgoing(Set<String> before) {
        try {
            return quickWait(SENT_BUBBLE_TIMEOUT).until(d -> {
                Set<String> created = createdSince(before);
                return created.isEmpty() ? null : created;
            });
        } catch (TimeoutException e) {
            log.info("Envio de áudio: o balão ainda está subindo; sigo sem esperar");
            return Set.of();
        }
    }

    /**
     * {@code data-id} de todos os balões na tela agora, enviados ou recebidos.
     *
     * Não dá para filtrar só os enviados: o WhatsApp marca "enviada por mim" com a pontinha
     * do balão ({@code tail-out}), que só aparece no primeiro balão de uma sequência. O áudio
     * sai logo depois do texto do bot, fica sem pontinha e nunca seria reconhecido. Como a
     * comparação é "antes e depois do envio", basta saber quais balões são novos.
     */
    private Set<String> bubbleIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (WebMessage message : readLastMessages(30)) {
            ids.add(message.dataId());
        }
        return ids;
    }

    /**
     * Espera que confere a página a cada 100 ms. A espera padrão do Selenium confere a cada
     * meio segundo, e no envio do áudio são várias esperas seguidas: menu, item, pré-visualização.
     */
    private WebDriverWait quickWait(Duration timeout) {
        return new WebDriverWait(driver, timeout, QUICK_POLL);
    }

    /** Fecha menu ou pré-visualização que tenham ficado abertos depois de uma falha. */
    private void closeMenus() {
        try {
            new Actions(driver).sendKeys(Keys.ESCAPE).perform();
        } catch (WebDriverException ignored) {
            // A página já pode estar em outro estado; o próximo envio recomeça do zero.
        }
    }

    private String visibleButtons() {
        try {
            Object labels = ((JavascriptExecutor) driver).executeScript(VISIBLE_BUTTONS_SCRIPT);
            return labels == null || labels.toString().isBlank() ? "nenhum" : labels.toString();
        } catch (WebDriverException e) {
            return "não consegui listar";
        }
    }

    /** Primeiro elemento visível entre os seletores, tentados em ordem. */
    private Optional<WebElement> firstDisplayed(List<By> selectors) {
        for (By selector : selectors) {
            for (WebElement element : driver.findElements(selector)) {
                if (element.isDisplayed()) {
                    return Optional.of(element);
                }
            }
        }
        return Optional.empty();
    }
}
