package br.com.assistant.transcription;

import br.com.assistant.messaging.AudioAttachment;
import br.com.assistant.text.Cpf;
import br.com.assistant.text.SpokenNumbers;

/**
 * Arruma os números do texto devolvido por qualquer provedor (padrão Decorator).
 *
 * Cada reconhecedor escreve número de um jeito: o Vosk devolve tudo por extenso, o
 * Parakeet da NVIDIA já devolve algarismos mas sem pontuação. Passando todos por aqui,
 * a resposta sai no mesmo formato, venha de onde vier.
 */
public class NormalizingSpeechToText implements SpeechToText {

    private final SpeechToText delegate;

    public NormalizingSpeechToText(SpeechToText delegate) {
        this.delegate = delegate;
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public String transcribe(AudioAttachment audio) {
        return normalize(delegate.transcribe(audio));
    }

    /**
     * Escreve os números por extenso com algarismos e pontua os CPF válidos.
     *
     * As duas etapas não fazem nada quando não há o que mudar, então aplicar num texto
     * que já veio pronto é inofensivo.
     */
    static String normalize(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        return Cpf.format(SpokenNumbers.toDigits(text));
    }
}
