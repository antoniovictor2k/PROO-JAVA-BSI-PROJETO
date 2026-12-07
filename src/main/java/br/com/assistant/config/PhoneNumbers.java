package br.com.assistant.config;

/** Utilitário para normalizar números de telefone. */
public final class PhoneNumbers {

    private PhoneNumbers() {
        // Classe utilitária: não deve ser instanciada
    }

    /** Remove tudo que não for dígito. Ex.: "+55 (98) 99999-9999" -> "5598999999999". */
    public static String digitsOnly(String value) {
        return value == null ? "" : value.replaceAll("\\D", "");
    }

    /**
     * Variações de um número brasileiro com e sem o nono dígito.
     * Ex.: "558291981626" -> {"558291981626", "5582991981626"}.
     */
    public static java.util.Set<String> withNinthDigitVariants(String value) {
        String n = digitsOnly(value);
        java.util.Set<String> result = new java.util.HashSet<>();
        if (n.isEmpty()) {
            return result;
        }
        result.add(n);
        if (n.startsWith("55") && n.length() == 12) {
            result.add(n.substring(0, 4) + "9" + n.substring(4));
        } else if (n.startsWith("55") && n.length() == 13 && n.charAt(4) == '9') {
            result.add(n.substring(0, 4) + n.substring(5));
        }
        return result;
    }
}
