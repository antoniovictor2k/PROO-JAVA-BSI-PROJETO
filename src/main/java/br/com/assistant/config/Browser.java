package br.com.assistant.config;

import java.util.Locale;

/** Navegador que o Selenium controla para abrir o WhatsApp Web (whatsapp.browser). */
public enum Browser {

    /** Google Chrome: funciona igual no Windows e no macOS (padrão). */
    CHROME,

    /** Microsoft Edge: já vem instalado no Windows. */
    EDGE;

    public static Browser from(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ConfigException("whatsapp.browser inválido: " + value + " (use chrome ou edge)", e);
        }
    }
}
