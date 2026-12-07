package br.com.assistant.transcription;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testes do controle do modelo baixado. Nenhum acessa a internet: o endereco invalido
 * aponta para uma porta fechada da propria maquina, entao a conexao falha na hora.
 */
class VoskModelDownloaderTest {

    /** Porta reservada que nunca aceita conexao. */
    private static final String UNREACHABLE = "http://127.0.0.1:1/modelo.zip";

    private static final String MARKER = ".pronto";

    @TempDir
    Path modelDir;

    private void markAsInstalled(String url) throws IOException {
        Files.createDirectories(modelDir);
        Files.writeString(modelDir.resolve(MARKER), url, StandardCharsets.UTF_8);
    }

    @Test
    void usesTheModelAlreadyInstalled() throws IOException {
        markAsInstalled(UNREACHABLE);

        // Devolve true sem baixar nada: se tentasse, a conexao falharia.
        assertTrue(VoskModelDownloader.ensureModel(modelDir, UNREACHABLE));
    }

    @Test
    void downloadsAgainWhenTheConfiguredModelChanges() throws IOException {
        markAsInstalled("https://exemplo.invalido/modelo-antigo.zip");
        Path leftover = modelDir.resolve("am").resolve("final.mdl");
        Files.createDirectories(leftover.getParent());
        Files.writeString(leftover, "modelo antigo");

        assertFalse(VoskModelDownloader.ensureModel(modelDir, UNREACHABLE));
        // Apagou o modelo antigo antes de tentar, para os dois nao se misturarem.
        assertFalse(Files.exists(leftover));
    }

    @Test
    void refusesWhenNoUrlIsConfigured() {
        assertFalse(VoskModelDownloader.ensureModel(modelDir, "  "));
    }

    @Test
    void reportsFailureWhenTheDownloadDoesNotWork() {
        assertFalse(VoskModelDownloader.ensureModel(modelDir, UNREACHABLE));
        // Sem marcador: na proxima execucao ele tenta de novo.
        assertFalse(Files.exists(modelDir.resolve(MARKER)));
    }
}
