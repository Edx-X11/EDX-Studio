package xyz.etworks.studio.data;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class DataRegistry {
    private final Map<String, Map<String, DataEntry>> types = new ConcurrentHashMap<>();

    public record DataEntry(String id, Map<String, Object> components) {
        public DataEntry {
            components = Map.copyOf(components);
        }
    }

    public void register(String dataType, String id, Map<String, Object> components) {
        Objects.requireNonNull(dataType);
        Objects.requireNonNull(id);
        types.computeIfAbsent(dataType, ignored -> new ConcurrentHashMap<>())
            .put(id, new DataEntry(id, components));
    }

    public Optional<DataEntry> find(String dataType, String id) {
        Map<String, DataEntry> entries = types.get(dataType);
        return entries == null ? Optional.empty() : Optional.ofNullable(entries.get(id)).map(entry -> entry);
    }

    public int reloadCount() {
        return types.values().stream().mapToInt(Map::size).sum();
    }

    public void clearAndReload(Map<String, Map<String, Map<String, Object>>> snapshot) {
        types.clear();
        snapshot.forEach((type, entries) -> entries.forEach((id, components) -> register(type, id, components)));
    }
}
