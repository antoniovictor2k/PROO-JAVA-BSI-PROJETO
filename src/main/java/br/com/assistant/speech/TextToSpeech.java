package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;

/**
 * Porta de saída para síntese de voz: texto entra, áudio sai (padrão Strategy).
 *
 * É o espelho de {@link br.com.assistant.transcription.SpeechToText}: o bot depende só
 * desta interface, então trocar a voz usada não mexe em nenhuma outra classe.
 */
public interface TextToSpeech {

    /** Nome curto do provedor, usado nos logs. */
    String name();

    /**
     * Gera o áudio da fala.
     *
     * @param text texto a ser falado
     * @return arquivo de áudio pronto para enviar
     * @throws SpeechSynthesisException se a síntese falhar
     */
    AudioAttachment synthesize(String text);
}
