package br.com.assistant.speech;

import br.com.assistant.messaging.AudioAttachment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Voz do próprio sistema operacional (padrão Adapter).
 *
 * No Windows usa as vozes do próprio Windows pela API WinRT, que enxerga o catálogo novo
 * (OneCore), onde fica o "Microsoft Daniel", voz masculina brasileira. Se essa API não
 * existir na máquina, cai no SAPI antigo, que só tem a "Microsoft Maria Desktop". No macOS
 * usa o comando {@code say}, com a voz "Luciana". Em todos os casos não há download, chave
 * nem dependência nova: só o que já vem instalado.
 *
 * <p>É a reserva da síntese, o mesmo papel que o Vosk tem na transcrição: a voz soa
 * mais robótica que a de um serviço na nuvem, mas funciona sem internet.
 */
public class SystemTextToSpeech implements TextToSpeech {

    private static final Logger log = LoggerFactory.getLogger(SystemTextToSpeech.class);

    /** Voz masculina brasileira que acompanha o Windows 10 e 11. */
    public static final String DEFAULT_WINDOWS_VOICE = "Microsoft Daniel";

    /** Voz brasileira que acompanha o macOS. */
    public static final String DEFAULT_MAC_VOICE = "Luciana";

    /** Taxa de amostragem do WAV gerado pelo SAPI antigo e pelo macOS. */
    private static final int SAMPLE_RATE = 16_000;

    private static final long TIMEOUT_SECONDS = 60;

    /**
     * Script que fala o texto e grava o WAV. Recebe, nesta ordem: arquivo com o texto,
     * arquivo de saída e nome da voz.
     *
     * <p>Tenta primeiro o WinRT, procurando a voz pelo nome (basta um pedaço, como "Daniel");
     * sem ela, escolhe uma voz brasileira masculina e, sem essa, qualquer brasileira. Se o
     * WinRT falhar, usa o SAPI antigo.
     *
     * <p>O texto vai por arquivo, e não na linha de comando, para que acento, aspas e
     * quebra de linha cheguem intactos e nada do que o contato escreveu vire comando.
     */
    private static final String WINDOWS_SCRIPT = """
            param([string]$TextFile, [string]$OutFile, [string]$Voice)
            $ErrorActionPreference = 'Stop'
            $text = [System.IO.File]::ReadAllText($TextFile, [System.Text.Encoding]::UTF8)
            $name = ($Voice -replace '^Microsoft ', '' -replace ' Desktop$', '').Trim()

            try {
                Add-Type -AssemblyName System.Runtime.WindowsRuntime
                $null = [Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime]
                $voices = [Windows.Media.SpeechSynthesis.SpeechSynthesizer]::AllVoices
                $chosen = $voices | Where-Object { $name -and $_.DisplayName -like "*$name*" } | Select-Object -First 1
                if (-not $chosen) { $chosen = $voices | Where-Object { $_.Language -eq 'pt-BR' -and $_.Gender -eq 'Male' } | Select-Object -First 1 }
                if (-not $chosen) { $chosen = $voices | Where-Object { $_.Language -eq 'pt-BR' } | Select-Object -First 1 }
                if (-not $chosen) { throw 'nenhuma voz brasileira no WinRT' }

                $synth = New-Object Windows.Media.SpeechSynthesis.SpeechSynthesizer
                $synth.Voice = $chosen
                $asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
                    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' } | Select-Object -First 1
                $task = $asTask.MakeGenericMethod([Windows.Media.SpeechSynthesis.SpeechSynthesisStream]).Invoke($null, @($synth.SynthesizeTextToStreamAsync($text)))
                if (-not $task.Wait(50000)) { throw 'a voz demorou demais' }
                $stream = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($task.Result)
                $file = [System.IO.File]::Create($OutFile)
                try { $stream.CopyTo($file) } finally { $file.Close(); $stream.Dispose(); $synth.Dispose() }
                exit 0
            } catch {
                [Console]::Error.WriteLine("WinRT indisponivel ($($_.Exception.Message)); usando o SAPI")
            }

            Add-Type -AssemblyName System.Speech
            $sapi = New-Object System.Speech.Synthesis.SpeechSynthesizer
            try {
                $found = $sapi.GetInstalledVoices() | Where-Object { $name -and $_.VoiceInfo.Name -like "*$name*" } | Select-Object -First 1
                if ($found) { $sapi.SelectVoice($found.VoiceInfo.Name) }
                else { $sapi.SelectVoiceByHints([System.Speech.Synthesis.VoiceGender]::NotSet, [System.Speech.Synthesis.VoiceAge]::NotSet, 0, [System.Globalization.CultureInfo]::new('pt-BR')) }
                $format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(%d, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
                $sapi.SetOutputToWaveFile($OutFile, $format)
                $sapi.Speak($text)
            } finally {
                $sapi.Dispose()
            }
            """.formatted(SAMPLE_RATE);

    private final String voice;
    private final Os os;

    /** Sistemas em que a síntese local funciona. */
    private enum Os { WINDOWS, MAC, OTHER }

    public SystemTextToSpeech() {
        this(null);
    }

    /** @param voice nome da voz; null ou vazio usa a voz brasileira padrão do sistema */
    public SystemTextToSpeech(String voice) {
        this.os = currentOs();
        this.voice = (voice == null || voice.isBlank()) ? defaultVoice(os) : voice.strip();
    }

    /** true quando o sistema atual tem uma voz que sabemos usar. */
    public static boolean isSupported() {
        return currentOs() != Os.OTHER;
    }

    @Override
    public String name() {
        return "sistema";
    }

    @Override
    public AudioAttachment synthesize(String text) {
        if (text == null || text.isBlank()) {
            throw new SpeechSynthesisException("Não há texto para falar");
        }
        if (os == Os.OTHER) {
            throw new SpeechSynthesisException(
                    "A voz do sistema só está disponível no Windows e no macOS");
        }

        Path folder = null;
        try {
            folder = Files.createTempDirectory("assistant-tts-");
            Path textFile = folder.resolve("fala.txt");
            Path wavFile = folder.resolve("fala.wav");
            Files.writeString(textFile, text, StandardCharsets.UTF_8);

            run(commandFor(folder, textFile, wavFile));

            if (!Files.exists(wavFile) || Files.size(wavFile) == 0) {
                throw new SpeechSynthesisException("A voz do sistema não gerou áudio nenhum");
            }
            byte[] wav = Files.readAllBytes(wavFile);
            log.debug("Áudio gerado pela voz \"{}\": {} bytes", voice, wav.length);
            return new AudioAttachment(wav, "audio/wav");
        } catch (IOException e) {
            throw new SpeechSynthesisException("Falha ao gerar o áudio da fala: " + e.getMessage(), e);
        } finally {
            deleteTree(folder);
        }
    }

    /** Monta a linha de comando do sistema atual. */
    private List<String> commandFor(Path folder, Path textFile, Path wavFile) throws IOException {
        if (os == Os.MAC) {
            return List.of("say", "-v", voice, "-f", textFile.toString(),
                    "-o", wavFile.toString(),
                    "--file-format=WAVE", "--data-format=LEI16@" + SAMPLE_RATE);
        }
        Path script = folder.resolve("falar.ps1");
        Files.writeString(script, WINDOWS_SCRIPT, StandardCharsets.UTF_8);
        return List.of("powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                "-File", script.toString(), textFile.toString(), wavFile.toString(), voice);
    }

    /** Roda o programa e só volta quando ele termina, reclamando se der erro. */
    private static void run(List<String> command) throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output;
        try (var stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8).strip();
        }
        try {
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new SpeechSynthesisException("A voz do sistema demorou demais para responder");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new SpeechSynthesisException("Síntese de voz interrompida", e);
        }
        if (process.exitValue() != 0) {
            throw new SpeechSynthesisException("A voz do sistema falhou: "
                    + (output.isBlank() ? "código " + process.exitValue() : firstLine(output)));
        }
    }

    private static String firstLine(String text) {
        int breakAt = text.indexOf('\n');
        String line = breakAt < 0 ? text : text.substring(0, breakAt);
        return line.length() > 200 ? line.substring(0, 200) + "..." : line.strip();
    }

    private static Os currentOs() {
        String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (name.contains("win")) {
            return Os.WINDOWS;
        }
        return name.contains("mac") ? Os.MAC : Os.OTHER;
    }

    private static String defaultVoice(Os os) {
        return os == Os.MAC ? DEFAULT_MAC_VOICE : DEFAULT_WINDOWS_VOICE;
    }

    /** Apaga a pasta temporária sem derrubar o envio se alguma sobra ficar para trás. */
    private static void deleteTree(Path folder) {
        if (folder == null) {
            return;
        }
        try (var paths = Files.walk(folder)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    log.debug("Não consegui apagar {}", path);
                }
            });
        } catch (IOException e) {
            log.debug("Não consegui limpar a pasta temporária {}", folder);
        }
    }
}
