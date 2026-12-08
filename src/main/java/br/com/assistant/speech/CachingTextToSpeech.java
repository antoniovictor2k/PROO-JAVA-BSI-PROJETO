package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Guarda os áudios já gerados (padrão Decorator).
 *
 * As falas fixas do roteiro (boas-vindas, despedida, "não entendi"...) são geradas uma vez só,
 * e ficam em disco: nas próximas execuções saem prontas. Frases com valores que mudam
 * (empresa, valor, data) também entram no cache, mas raramente se repetem.
 */
public class CachingTextToSpeech implements TextToSpeech {

    private static final Logger log = LoggerFactory.getLogger(CachingTextToSpeech.class);

    private final TextToSpeech delegate;
    private final Path folder;
    private final Map<String, AudioAttachment> memory = new ConcurrentHashMap<>();

    /** @param folder pasta dos áudios prontos; null guarda só na memória */
    public CachingTextToSpeech(TextToSpeech delegate, Path folder) {
        this.delegate = delegate;
        this.folder = folder;
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public AudioAttachment synthesize(String text) {
        String key = keyOf(text);
        AudioAttachment cached = memory.get(key);
        if (cached != null) {
            return cached;
        }
        AudioAttachment fromDisk = read(key);
        if (fromDisk != null) {
            memory.put(key, fromDisk);
            return fromDisk;
        }
        AudioAttachment fresh = delegate.synthesize(text);
        memory.put(key, fresh);
        write(key, fresh);
        return fresh;
    }

    /**
     * Gera de antemão os áudios das frases, para a primeira resposta já sair pronta.
     *
     * @return quantas frases ficaram prontas
     */
    public int warmUp(Collection<String> texts) {
        int ready = 0;
        for (String text : texts) {
            try {
                synthesize(text);
                ready++;
            } catch (RuntimeException e) {
                log.debug("Não consegui preparar o áudio de \"{}\": {}", text, e.getMessage());
            }
        }
        return ready;
    }

    /** A voz entra na chave: trocar de voz não reaproveita áudio da voz antiga. */
    private String keyOf(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((delegate.name() + "\n" + text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** No disco, a extensão do arquivo guarda o tipo do áudio. */
    private AudioAttachment read(String key) {
        if (folder == null) {
            return null;
        }
        for (String[] kind : new String[][] {{"ogg", "audio/ogg; codecs=opus"}, {"wav", "audio/wav"}}) {
            Path file = folder.resolve(key + "." + kind[0]);
            if (Files.isRegularFile(file)) {
                try {
                    return new AudioAttachment(Files.readAllBytes(file), kind[1]);
                } catch (IOException e) {
                    log.debug("Não consegui ler {}", file);
                }
            }
        }
        return null;
    }

    private void write(String key, AudioAttachment audio) {
        if (folder == null) {
            return;
        }
        String extension = audio.baseMimeType().contains("ogg") ? "ogg" : "wav";
        try {
            Files.createDirectories(folder);
            Path temp = Files.createTempFile(folder, key, ".tmp");
            Files.write(temp, audio.data());
            Files.move(temp, folder.resolve(key + "." + extension),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.debug("Não consegui guardar o áudio em {}: {}", folder, e.getMessage());
        }
    }
}
