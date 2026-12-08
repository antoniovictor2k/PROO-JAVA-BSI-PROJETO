package br.com.assistant.conversation;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Empresas que o Tonhão conhece, com os apelidos e erros de transcrição mais comuns.
 *
 * Serve para transformar "equatorio" ou "clara" no nome oficial, tanto na resposta da IA
 * quanto na interpretação por palavras-chave.
 */
public final class Companies {

    /** Nome oficial e formas de escrever (já sem acento e em minúsculas). */
    private static final Map<String, List<String>> KNOWN = new LinkedHashMap<>();

    static {
        KNOWN.put("Equatorial", List.of("equatorial", "cemar"));
        KNOWN.put("CAEMA", List.of("caema"));
        KNOWN.put("Claro", List.of("claro"));
        KNOWN.put("Vivo", List.of("vivo"));
        KNOWN.put("TIM", List.of("tim"));
    }

    private Companies() {
    }

    /** Nomes oficiais, na ordem em que aparecem na lista. */
    public static List<String> names() {
        return List.copyOf(KNOWN.keySet());
    }

    /**
     * Nome oficial da empresa citada em {@code name}, aceitando erro de transcrição.
     * Se não for nenhuma conhecida, devolve o próprio nome, limpo; se vier vazio, nada.
     */
    public static Optional<String> canonical(String name) {
        if (name == null || name.isBlank() || "null".equalsIgnoreCase(name.strip())) {
            return Optional.empty();
        }
        return findIn(name).or(() -> Optional.of(name.strip()));
    }

    /** Primeira empresa conhecida citada no texto, ou vazio. */
    public static Optional<String> findIn(String text) {
        List<String> words = TextMatching.words(text);
        for (Map.Entry<String, List<String>> company : KNOWN.entrySet()) {
            for (String alias : company.getValue()) {
                for (String word : words) {
                    if (TextMatching.sounds(word, alias)) {
                        return Optional.of(company.getKey());
                    }
                }
            }
        }
        return Optional.empty();
    }
}
