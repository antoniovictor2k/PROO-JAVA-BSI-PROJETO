package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.AudioConversionException;
import br.com.assistant.messaging.AudioConverter;
import br.com.assistant.text.Cpf;
import br.com.assistant.text.SpokenNumbers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Transcreve o áudio na própria máquina, com o Vosk (padrão Strategy).
 *
 * Não usa internet, chave de API nem conta em serviço nenhum: o reconhecimento roda
 * localmente a partir de um modelo de português baixado uma única vez.
 *
 * O Vosk só aceita WAV PCM 16 bits, 16 kHz, mono. Como o WhatsApp entrega OGG/Opus,
 * o {@link AudioConverter} faz a tradução antes (hoje, usando o próprio navegador).
 */
public class VoskSpeechToText implements SpeechToText {

    private static final Logger log = LoggerFactory.getLogger(VoskSpeechToText.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Tamanho do cabeçalho de um WAV PCM simples. */
    private static final int WAV_HEADER_SIZE = 44;

    /** Pedaços enviados ao reconhecedor por vez. */
    private static final int CHUNK_SIZE = 4_096;

    /** Hipóteses pedidas ao reconhecedor quando a frase parece ter um documento. */
    private static final int MAX_ALTERNATIVES = 10;

    /**
     * Abaixo disso o reconhecedor estava chutando, e vale avisar em vez de entregar a
     * frase errada com cara de certeza. A escala do Vosk vai de 0 a 1.
     */
    private static final double LOW_CONFIDENCE = 0.80;

    /** Aviso anexado à transcrição quando a confiança ficou baixa. */
    static final String DOUBT_NOTE = "(não tenho certeza do que ouvi)";

    private final Path modelDir;
    private final AudioConverter converter;

    /** Carregado só na primeira transcrição: ocupa memória e demora alguns segundos. */
    private Model model;

    public VoskSpeechToText(Path modelDir, AudioConverter converter) {
        this.modelDir = modelDir;
        this.converter = converter;
    }

    @Override
    public String name() {
        return "vosk";
    }

    @Override
    public String transcribe(AudioAttachment audio) {
        byte[] pcm = extractPcm(toWav(audio));
        if (pcm.length == 0) {
            throw new TranscriptionException("O áudio convertido ficou vazio", false);
        }

        try (Recognizer recognizer = new Recognizer(model(), AudioConverter.SAMPLE_RATE)) {
            // Pede a confiança palavra por palavra, para saber quando o resultado é chute.
            recognizer.setWords(true);
            feed(recognizer, pcm);
            JsonNode result = JSON.readTree(recognizer.getFinalResult());
            String heard = result.path("text").asText("").strip();
            if (heard.isBlank()) {
                throw new TranscriptionException("Não entendi nada no áudio", false);
            }
            String text = Cpf.format(numbersOf(heard, pcm));
            double confidence = averageConfidence(result);
            log.debug("Transcrição local: \"{}\" (confiança {})", text, confidence);
            if (confidence >= 0 && confidence < LOW_CONFIDENCE) {
                log.info("Confiança baixa ({}) na transcrição: avisando quem mandou o áudio",
                        String.format("%.2f", confidence));
                return text + "\n" + DOUBT_NOTE;
            }
            return text;
        } catch (IOException e) {
            throw new TranscriptionException("Falha ao ler a resposta do Vosk: " + e.getMessage(), false, e);
        } catch (RuntimeException e) {
            if (e instanceof TranscriptionException te) {
                throw te;
            }
            throw new TranscriptionException("Falha no reconhecimento local: " + e.getMessage(), false, e);
        }
    }

    /**
     * Escreve os números com algarismos e, se a frase parecer ter um documento, procura
     * entre as hipóteses do reconhecedor uma em que o CPF feche a conta.
     */
    private String numbersOf(String heard, byte[] pcm) throws IOException {
        String text = SpokenNumbers.toDigits(heard);
        if (!VoskNumberSearch.looksLikeDocument(text)) {
            return text;
        }
        log.debug("A frase parece ter um documento: conferindo as hipóteses do reconhecedor");
        return VoskNumberSearch.firstWithValidCpf(alternatives(pcm)).orElse(text);
    }

    /** Roda o reconhecimento de novo pedindo várias hipóteses em vez de uma só. */
    private JsonNode alternatives(byte[] pcm) throws IOException {
        try (Recognizer recognizer = new Recognizer(model(), AudioConverter.SAMPLE_RATE)) {
            recognizer.setMaxAlternatives(MAX_ALTERNATIVES);
            feed(recognizer, pcm);
            return JSON.readTree(recognizer.getFinalResult()).path("alternatives");
        }
    }

    /** Entrega o áudio ao reconhecedor em pedaços. */
    private static void feed(Recognizer recognizer, byte[] pcm) {
        for (int offset = 0; offset < pcm.length; offset += CHUNK_SIZE) {
            int length = Math.min(CHUNK_SIZE, pcm.length - offset);
            byte[] chunk = new byte[length];
            System.arraycopy(pcm, offset, chunk, 0, length);
            recognizer.acceptWaveForm(chunk, length);
        }
    }

    private AudioAttachment toWav(AudioAttachment audio) {
        if ("audio/wav".equals(audio.baseMimeType())) {
            return audio;
        }
        try {
            return converter.toWav16kMono(audio);
        } catch (AudioConversionException e) {
            throw new TranscriptionException("Não consegui converter o áudio: " + e.getMessage(), false, e);
        }
    }

    /** Descarta o cabeçalho do WAV e devolve só as amostras. */
    private static byte[] extractPcm(AudioAttachment wav) {
        byte[] data = wav.data();
        if (data.length <= WAV_HEADER_SIZE) {
            return new byte[0];
        }
        byte[] pcm = new byte[data.length - WAV_HEADER_SIZE];
        System.arraycopy(data, WAV_HEADER_SIZE, pcm, 0, pcm.length);
        return pcm;
    }

    /**
     * Média da confiança das palavras reconhecidas.
     *
     * O Vosk devolve {@code {"text": "...", "result": [{"word": "...", "conf": 0.97}, ...]}}.
     *
     * @return a média de 0 a 1, ou -1 quando o Vosk não informou nenhuma confiança
     */
    private static double averageConfidence(JsonNode result) {
        JsonNode words = result.path("result");
        if (!words.isArray() || words.isEmpty()) {
            return -1;
        }
        double sum = 0;
        int counted = 0;
        for (JsonNode word : words) {
            JsonNode conf = word.path("conf");
            if (conf.isNumber()) {
                sum += conf.asDouble();
                counted++;
            }
        }
        return counted == 0 ? -1 : sum / counted;
    }

    /** Carrega o modelo uma única vez (é caro) e avisa claramente se ele não estiver no lugar. */
    private synchronized Model model() {
        if (model != null) {
            return model;
        }
        if (!Files.isDirectory(modelDir)) {
            throw new TranscriptionException(
                    "modelo do Vosk não encontrado em " + modelDir.toAbsolutePath()
                            + ". Rode o bot de novo para baixá-lo automaticamente.", false);
        }
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            log.info("Carregando o modelo de voz em {} (demora alguns segundos na primeira vez)...",
                    modelDir.toAbsolutePath());
            model = new Model(modelDir.toAbsolutePath().toString());
            log.info("Modelo de voz carregado.");
            return model;
        } catch (IOException | RuntimeException e) {
            throw new TranscriptionException(
                    "Falha ao carregar o modelo do Vosk: " + e.getMessage(), false, e);
        }
    }
}
