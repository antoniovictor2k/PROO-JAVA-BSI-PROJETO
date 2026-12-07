package br.com.assistant.messaging.selenium;

import br.com.assistant.config.Browser;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.chromium.ChromiumOptions;
import org.openqa.selenium.edge.EdgeDriver;
import org.openqa.selenium.edge.EdgeOptions;

import java.nio.file.Path;
import java.util.List;

/**
 * Cria o navegador controlado pelo Selenium (padrão Factory).
 * O driver do navegador é baixado automaticamente pelo Selenium Manager.
 */
final class BrowserFactory {

    private BrowserFactory() {
    }

    /**
     * @param browser    navegador escolhido no config.properties
     * @param profileDir pasta do perfil: guarda o login do WhatsApp Web entre execuções
     * @param headless   true para rodar sem abrir janela
     */
    static WebDriver create(Browser browser, Path profileDir, boolean headless) {
        return switch (browser) {
            case CHROME -> new ChromeDriver(configure(new ChromeOptions(), profileDir, headless));
            case EDGE -> new EdgeDriver(configure(new EdgeOptions(), profileDir, headless));
        };
    }

    // O WhatsApp Web recusa navegadores "HeadlessChrome"; usamos o identificador de um Chrome comum.
    private static final String DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static <T extends ChromiumOptions<?>> T configure(T options, Path profileDir, boolean headless) {
        if (headless) {
            options.addArguments("--headless=new", "--user-agent=" + DESKTOP_USER_AGENT);
        }
        options.addArguments(
                "--user-data-dir=" + profileDir.toAbsolutePath(),
                "--window-size=1200,900",
                "--lang=pt-BR",
                // Permite tocar o áudio sem clique do usuário (necessário para baixar mensagens de voz)
                "--autoplay-policy=no-user-gesture-required",
                "--mute-audio",
                // Evita que o site identifique o navegador como automatizado
                "--disable-blink-features=AutomationControlled");
        options.setExperimentalOption("excludeSwitches", List.of("enable-automation"));
        return options;
    }
}
