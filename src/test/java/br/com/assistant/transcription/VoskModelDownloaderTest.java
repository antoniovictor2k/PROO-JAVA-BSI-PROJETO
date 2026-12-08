package br.com.assistant.transcription;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
    void skipsTheRescoreFolderWhenUnpacking() throws IOException {
        byte[] zip = zipWith(
                "vosk-model-pt/am/final.mdl",
                "vosk-model-pt/graph/HCLG.fst",
                "vosk-model-pt/rescore/G.carpa");

        VoskModelDownloader.unzipInto(new ByteArrayInputStream(zip), modelDir);

        // A pasta raiz do arquivo some e os arquivos uteis ficam na raiz do modelo.
        assertTrue(Files.exists(modelDir.resolve("am").resolve("final.mdl")));
        assertTrue(Files.exists(modelDir.resolve("graph").resolve("HCLG.fst")));
        // O rescore passa de 2 GB no modelo grande e derruba o carregamento: nao entra.
        assertFalse(Files.exists(modelDir.resolve("rescore")));
    }

    @Test
    void removesTheRescoreFolderLeftByAnOlderDownload() throws IOException {
        markAsInstalled(UNREACHABLE);
        Path leftover = modelDir.resolve("rescore").resolve("G.carpa");
        Files.createDirectories(leftover.getParent());
        Files.writeString(leftover, "modelo de linguagem gigante");

        assertTrue(VoskModelDownloader.ensureModel(modelDir, UNREACHABLE));
        assertFalse(Files.exists(modelDir.resolve("rescore")));
    }

    @Test
    void rejectsPathsThatEscapeTheModelFolder() {
        byte[] zip = zipWith("vosk-model-pt/../../fora.txt");

        assertThrows(IOException.class,
                () -> VoskModelDownloader.unzipInto(new ByteArrayInputStream(zip), modelDir));
    }

    /** Monta um zip em memoria com um arquivo de uma linha para cada nome. */
    private static byte[] zipWith(String... names) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(name.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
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
