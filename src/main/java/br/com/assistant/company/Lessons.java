package br.com.assistant.company;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * O que o agente aprendeu conversando com a empresa ("no menu, a segunda via é a opção 5").
 *
 * Fica num arquivo de texto, uma lição por linha, e vai junto para a IA nas próximas conversas.
 * Lições repetidas são ignoradas.
 */
class Lessons {

    private static final Logger log = LoggerFactory.getLogger(Lessons.class);
    private static final int MAX = 30;

    private final Path file;
    private final Set<String> lessons = new LinkedHashSet<>();

    Lessons(Path file) {
        this.file = file;
        if (file != null && Files.exists(file)) {
            try {
                Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                        .map(String::strip).filter(l -> !l.isEmpty()).forEach(lessons::add);
            } catch (IOException e) {
                log.warn("Não consegui ler o aprendizado em {}: {}", file, e.getMessage());
            }
        }
    }

    synchronized void learn(String lesson) {
        if (!lessons.add(lesson)) {
            return;
        }
        log.info("Aprendi: {}", lesson);
        if (file != null) {
            try {
                Files.writeString(file, lesson + System.lineSeparator(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                log.warn("Não consegui guardar o aprendizado: {}", e.getMessage());
            }
        }
    }

    /** As lições mais recentes, no máximo {@value #MAX}. */
    synchronized List<String> all() {
        List<String> list = new ArrayList<>(lessons);
        return list.subList(Math.max(0, list.size() - MAX), list.size());
    }
}
