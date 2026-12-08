package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;

/**
 * Converte um arquivo de áudio em texto (padrão Strategy).
 * Diferentes provedores (NVIDIA, Vosk, …) implementam a mesma interface.
 */
public interface SpeechToText {

    /** Nome curto do provedor, usado nos logs. Ex.: "nvidia", "vosk". */
    String name();

    /**
     * Transcreve o áudio. Lança {@link TranscriptionException} em caso de falha
     * (rede, erro HTTP, timeout, resposta inválida).
     */
    String transcribe(AudioAttachment audio);
}
