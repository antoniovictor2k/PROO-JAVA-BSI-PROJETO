package br.com.assistant.bot.handler;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.messaging.IncomingMessage;
import br.com.assistant.transcription.SpeechToText;
import br.com.assistant.transcription.TranscriptionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Trata mensagens de voz: transcreve com o {@link SpeechToText} e devolve o texto. */
public class AudioTranscriptionHandler implements MessageHandler {

    private static final Logger log = LoggerFactory.getLogger(AudioTranscriptionHandler.class);

    private final SpeechToText speechToText;

    /** Pode receber {@code null} quando nenhuma chave está configurada. */
    public AudioTranscriptionHandler(SpeechToText speechToText) {
        this.speechToText = speechToText;
    }

    @Override
    public boolean canHandle(IncomingMessage message) {
        return message.voice();
    }

    @Override
    public String handle(IncomingMessage message) {
        if (speechToText == null) {
            return "Transcrição de áudio não configurada. Preencha nvidia.api-key ou deixe"
                    + " vosk.enabled=true no config.properties.";
        }
        AudioAttachment audio = message.audio().orElse(null);
        if (audio == null) {
            log.warn("Áudio sem arquivo baixado: {}", message.id());
            return "Não consegui ler esse áudio";
        }
        try {
            String text = speechToText.transcribe(audio);
            return "Você disse: " + text;
        } catch (TranscriptionException e) {
            log.error("Falha ao transcrever o áudio {}: {}", message.id(), e.getMessage());
            if (e.isRetryable()) {
                return "Não consegui transcrever esse áudio agora. Tente de novo em alguns segundos.";
            }
            // Erro permanente (chave inválida, modelo inexistente): mostra o motivo para não
            // perder tempo procurando no log.
            return "Não consegui transcrever esse áudio: " + summarize(e.getMessage())
                    + "\nConfira a chave e o modelo no config.properties.";
        }
    }

    /** Primeira linha do erro, encurtada: as respostas de erro das APIs são longas. */
    private static String summarize(String message) {
        if (message == null || message.isBlank()) {
            return "erro desconhecido";
        }
        String line = message.strip().split("\\R", 2)[0].strip();
        return line.length() > MAX_ERROR_LENGTH ? line.substring(0, MAX_ERROR_LENGTH) + "..." : line;
    }

    private static final int MAX_ERROR_LENGTH = 160;
}
