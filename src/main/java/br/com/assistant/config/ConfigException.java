package br.com.assistant.config;

/** Erro de configuração: arquivo ausente, chave obrigatória vazia ou valor inválido. */
public class ConfigException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ConfigException(String message) {
        super(message);
    }

    public ConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
