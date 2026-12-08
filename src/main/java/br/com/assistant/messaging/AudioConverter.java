package br.com.assistant.messaging;

/**
 * Converte um áudio para WAV PCM 16 bits, 16 kHz, mono (padrão Adapter).
 *
 * O WhatsApp entrega as mensagens de voz em OGG/Opus, formato que o Java não sabe
 * decodificar sozinho. Quem implementa esta interface resolve essa tradução —
 * hoje, o próprio navegador já aberto pelo Selenium.
 */
public interface AudioConverter {

    /** Formato aceito pelos reconhecedores offline: WAV PCM 16 bits, mono. */
    int SAMPLE_RATE = 16_000;

    /**
     * Devolve o mesmo áudio em WAV 16 kHz mono.
     *
     * @throws AudioConversionException se o áudio não puder ser convertido
     */
    AudioAttachment toWav16kMono(AudioAttachment source);

    /**
     * Devolve o áudio em OGG/Opus, o formato das mensagens de voz do WhatsApp e do Telegram.
     *
     * @throws AudioConversionException se o áudio não puder ser convertido
     */
    default AudioAttachment toOggOpus(AudioAttachment source) {
        throw new AudioConversionException("Este conversor não gera OGG/Opus");
    }
}
