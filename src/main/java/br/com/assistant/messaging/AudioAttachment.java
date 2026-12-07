package br.com.assistant.messaging;

import java.util.Locale;

/**
 * Arquivo de áudio recebido numa mensagem (ex.: mensagem de voz do WhatsApp).
 *
 * @param data     bytes do arquivo
 * @param mimeType tipo do arquivo, ex.: "audio/ogg; codecs=opus"
 */
public record AudioAttachment(byte[] data, String mimeType) {

    public AudioAttachment {
        data = data == null ? new byte[0] : data;
        mimeType = mimeType == null || mimeType.isBlank() ? "audio/ogg" : mimeType.strip();
    }

    /** Tipo sem parâmetros, ex.: "audio/ogg; codecs=opus" -> "audio/ogg". */
    public String baseMimeType() {
        int semicolon = mimeType.indexOf(';');
        return (semicolon >= 0 ? mimeType.substring(0, semicolon) : mimeType).strip().toLowerCase(Locale.ROOT);
    }

    /** Extensão de arquivo sugerida a partir do tipo (usada no upload multipart). */
    public String fileExtension() {
        return switch (baseMimeType()) {
            case "audio/mpeg", "audio/mp3" -> "mp3";
            case "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a";
            case "audio/wav", "audio/x-wav" -> "wav";
            case "audio/webm" -> "webm";
            default -> "ogg";
        };
    }

    @Override
    public String toString() {
        return "AudioAttachment[" + data.length + " bytes, " + mimeType + "]";
    }
}
