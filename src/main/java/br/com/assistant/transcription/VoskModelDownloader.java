package br.com.assistant.transcription;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Baixa e descompacta o modelo de voz do Vosk na primeira execução.
 *
 * O modelo tem cerca de 31 MB, então não entra no repositório: fica na pasta
 * {@code models/}, que está no .gitignore.
 */
public final class VoskModelDownloader {

    private static final Logger log = LoggerFactory.getLogger(VoskModelDownloader.class);

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofMinutes(90);

    /**
     * Arquivo que marca o modelo como completo: evita usar um download interrompido pela
     * metade. Guarda também o endereço de onde ele veio, para trocar o modelo sozinho
     * quando {@code vosk.model-url} mudar.
     */
    private static final String MARKER = ".pronto";

    /** De quanto em quanto baixado o progresso aparece no log. */
    private static final long PROGRESS_STEP_BYTES = 25L * 1024 * 1024;

    /**
     * Pasta do modelo que é descartada ao descompactar.
     *
     * Ela guarda um modelo de linguagem extra (G.carpa), usado só para reavaliar as
     * hipóteses no fim do reconhecimento. No modelo grande de português esse arquivo passa
     * de 2 GB, e o leitor de ARPA do Kaldi falha ao abri-lo ("ConstArpaLm section reading
     * failed"), derrubando o modelo inteiro. Sem ele o reconhecimento funciona bem e o
     * modelo ocupa cerca de 350 MB em vez de 2,6 GB.
     */
    private static final String DISCARDED_FOLDER = "rescore/";

    private VoskModelDownloader() {
    }

    /**
     * Garante que o modelo está em {@code modelDir}, baixando-o se necessário.
     *
     * @return true se o modelo está pronto para uso
     */
    public static boolean ensureModel(Path modelDir, String url) {
        if (url == null || url.isBlank()) {
            log.warn("Transcrição local: modelo ausente e vosk.model-url não configurado.");
            return false;
        }
        if (url.equals(installedUrl(modelDir))) {
            discardUnusableFolder(modelDir);
            return true;
        }
        try {
            if (Files.exists(modelDir)) {
                // Modelo antigo na pasta: apaga antes, senão os arquivos dos dois se misturam.
                log.info("O modelo configurado mudou. Trocando o que está em {}...", modelDir.toAbsolutePath());
                deleteTree(modelDir);
            }
            download(modelDir, url);
            Files.writeString(modelDir.resolve(MARKER), url, StandardCharsets.UTF_8);
            log.info("Modelo de voz pronto em {}", modelDir.toAbsolutePath());
            return true;
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.error("Falha ao baixar o modelo de voz: {}", reason(e));
            log.error("Baixe manualmente de {} e descompacte em {}", url, modelDir.toAbsolutePath());
            return false;
        }
    }

    private static void download(Path modelDir, String url) throws IOException, InterruptedException {
        log.info("Baixando o modelo de voz. Isso acontece só na primeira vez e pode demorar...");
        Files.createDirectories(modelDir);

        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(DOWNLOAD_TIMEOUT)
                .GET()
                .build();

        HttpResponse<InputStream> response =
                http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            throw new IOException("o servidor respondeu HTTP " + response.statusCode());
        }
        long total = response.headers().firstValueAsLong("content-length").orElse(-1);
        log.info("Tamanho do download: {}", total > 0 ? megabytes(total) : "desconhecido");
        try (InputStream body = new ProgressStream(response.body(), total)) {
            unzipInto(body, modelDir);
        }
        log.info("Download concluído. Descompactado em {}", modelDir.toAbsolutePath());
    }

    /** Apaga a pasta descartada de um modelo que foi baixado antes desta regra existir. */
    private static void discardUnusableFolder(Path modelDir) {
        Path folder = modelDir.resolve(DISCARDED_FOLDER.replace("/", ""));
        if (!Files.isDirectory(folder)) {
            return;
        }
        try {
            log.info("Removendo {}: o modelo não usa essa pasta e ela ocupa muito disco.", folder);
            deleteTree(folder);
        } catch (IOException e) {
            log.warn("Não consegui remover {}: {}", folder, e.getMessage());
        }
    }

    /** Endereço do modelo já instalado, ou null se não houver nenhum pronto. */
    private static String installedUrl(Path modelDir) {
        Path marker = modelDir.resolve(MARKER);
        if (!Files.isRegularFile(marker)) {
            return null;
        }
        try {
            return Files.readString(marker, StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            return null;
        }
    }

    /** Apaga a pasta inteira do modelo (arquivos primeiro, depois as pastas). */
    private static void deleteTree(Path root) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    /** Alguns erros de rede vêm sem texto: aí o nome da falha é a única pista útil. */
    private static String reason(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    private static String megabytes(long bytes) {
        return Math.round(bytes / (1024.0 * 1024.0)) + " MB";
    }

    /** Avisa no log de tempos em tempos: um download de mais de 1 GB em silêncio parece travado. */
    private static final class ProgressStream extends FilterInputStream {

        private final long total;
        private long read;
        private long nextReport = PROGRESS_STEP_BYTES;

        private ProgressStream(InputStream delegate, long total) {
            super(delegate);
            this.total = total;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                advance(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = super.read(buffer, offset, length);
            if (count > 0) {
                advance(count);
            }
            return count;
        }

        private void advance(long count) {
            read += count;
            if (read < nextReport) {
                return;
            }
            nextReport = read + PROGRESS_STEP_BYTES;
            if (total > 0) {
                log.info("Modelo de voz: {} de {} ({}%)", megabytes(read), megabytes(total),
                        Math.round(read * 100.0 / total));
            } else {
                log.info("Modelo de voz: {} baixados", megabytes(read));
            }
        }
    }

    /**
     * Descompacta o zip direto em {@code target}, descartando a pasta raiz que o arquivo
     * traz dentro (ex.: "vosk-model-small-pt-0.3/am/final.mdl" vira "am/final.mdl").
     */
    static void unzipInto(InputStream zipStream, Path target) throws IOException {
        Path root = target.toAbsolutePath().normalize();
        try (ZipInputStream zip = new ZipInputStream(zipStream)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String relative = stripFirstFolder(entry.getName());
                if (relative.isEmpty() || relative.startsWith(DISCARDED_FOLDER)) {
                    continue;
                }
                Path destination = root.resolve(relative).normalize();
                // Protege contra caminhos maliciosos do tipo "../../fora.txt" (Zip Slip).
                if (!destination.startsWith(root)) {
                    throw new IOException("caminho inválido no arquivo: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(destination);
                    continue;
                }
                Files.createDirectories(destination.getParent());
                Files.copy(zip, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /** Remove o primeiro nível do caminho ("pasta/arquivo" vira "arquivo"). */
    private static String stripFirstFolder(String name) {
        String normalized = name.replace('\\', '/');
        int slash = normalized.indexOf('/');
        return slash < 0 ? "" : normalized.substring(slash + 1);
    }
}
