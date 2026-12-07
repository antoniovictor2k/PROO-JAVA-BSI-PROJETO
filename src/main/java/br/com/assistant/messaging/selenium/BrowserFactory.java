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
     */
    static WebDriver create(Browser browser, Path profileDir) {
        return switch (browser) {
            case CHROME -> new ChromeDriver(configure(new ChromeOptions(), profileDir));
            case EDGE -> new EdgeDriver(configure(new EdgeOptions(), profileDir));
        };
    }

    private static <T extends ChromiumOptions<?>> T configure(T options, Path profileDir) {
        options.addArguments(
                "--user-data-dir=" + profileDir.toAbsolutePath(),
                "--window-size=1200,900",
                "--lang=pt-BR",
                // Evita que o site identifique o navegador como automatizado
                "--disable-blink-features=AutomationControlled");
        options.setExperimentalOption("excludeSwitches", List.of("enable-automation"));
        return options;
    }
}
