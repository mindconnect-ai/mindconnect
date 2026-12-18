package ai.mindconnect.taskqueue.file;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.SharedStateStore;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Shared state on files, for one process: everything under one id is a JSON file
 * {@code <id>.json} in the directory, {@code {"id": …, "values": {…}}}. Kept in memory and written
 * through under the store's monitor, which is what makes {@link #putIfAbsent} one step — the
 * directory's lock keeps every other process out (see {@link JsonDirectory}).
 */
public final class FileSharedStateStore implements SharedStateStore, AutoCloseable {

    private static final String ID = "id";
    private static final String VALUES = "values";

    private final JsonDirectory jsonDirectory;
    private final Map<String, Map<String, Object>> byId = new HashMap<>();

    /** Opens {@code directory}, creating it if needed, and reads what a previous run left there. */
    @SuppressWarnings("unchecked")
    public FileSharedStateStore(Path directory, JsonMapperFactory json) {
        this.jsonDirectory = new JsonDirectory(directory, json);
        for (Map<String, Object> document : jsonDirectory.readAll(Map.class)) {
            byId.put((String) document.get(ID), new LinkedHashMap<>((Map<String, Object>) document.get(VALUES)));
        }
    }

    @Override
    public synchronized boolean putIfAbsent(String id, String key, Object value) {
        if (scope(id).containsKey(key)) return false;
        put(id, key, value);
        return true;
    }

    @Override
    public synchronized void put(String id, String key, Object value) {
        scope(id).put(key, value);
        jsonDirectory.write(id, Map.of(ID, id, VALUES, byId.get(id)));
    }

    @Override
    public synchronized Optional<Object> get(String id, String key) {
        return Optional.ofNullable(byId.getOrDefault(id, Map.of()).get(key));
    }

    @Override
    public synchronized Map<String, Object> all(String id) {
        return new LinkedHashMap<>(byId.getOrDefault(id, Map.of()));
    }

    @Override
    public synchronized boolean remove(String id, String key) {
        Map<String, Object> values = byId.get(id);
        if (values == null || !values.containsKey(key)) return false;
        values.remove(key);
        if (values.isEmpty()) {
            byId.remove(id);
            jsonDirectory.delete(id);
        } else {
            jsonDirectory.write(id, Map.of(ID, id, VALUES, values));
        }
        return true;
    }

    @Override
    public synchronized int clear(String id) {
        Map<String, Object> gone = byId.remove(id);
        if (gone == null) return 0;
        jsonDirectory.delete(id);
        return gone.size();
    }

    /** Releases the directory; the store is not to be used afterwards. */
    @Override
    public synchronized void close() {
        jsonDirectory.close();
    }

    private Map<String, Object> scope(String id) {
        return byId.computeIfAbsent(id, key -> new LinkedHashMap<>());
    }
}
