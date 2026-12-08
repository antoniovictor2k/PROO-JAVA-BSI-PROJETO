package br.com.assistant.bot;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Guarda os IDs das últimas mensagens processadas para ignorar eventos repetidos.
 * Quando passa do limite, descarta os mais antigos.
 */
class RecentMessageIds {

    private final Map<String, Boolean> ids;

    RecentMessageIds(int capacity) {
        this.ids = new LinkedHashMap<>(capacity, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                return size() > capacity;
            }
        };
    }

    /** @return true se o ID é novo; false se já tinha sido visto */
    synchronized boolean add(String id) {
        if (id == null || id.isEmpty()) {
            return true;
        }
        return ids.putIfAbsent(id, Boolean.TRUE) == null;
    }

    /** @return true se o ID já foi visto */
    synchronized boolean contains(String id) {
        return id != null && ids.containsKey(id);
    }
}
