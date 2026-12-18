package xyz.etworks.studio.data;

import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class DataRegistry {
    private volatile Map<String, Map<String, DataEntry>> types = Map.of();
    private final Map<String, Set<String>> tags = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Set<String>>> tagCategories = new ConcurrentHashMap<>();

    public record DataEntry(String id, Map<String, Object> components) {
        public DataEntry {
            Objects.requireNonNull(id, "id");
            components = Map.copyOf(components);
        }
    }

    public synchronized void register(String dataType, String id, Map<String, Object> components) {
        Objects.requireNonNull(dataType, "dataType");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(components, "components");
        Map<String, Map<String, DataEntry>> updated = new HashMap<>(types);
        Map<String, DataEntry> entries = new HashMap<>(updated.getOrDefault(dataType, Map.of()));
        entries.put(id, new DataEntry(id, components));
        updated.put(dataType, Map.copyOf(entries));
        types = Map.copyOf(updated);
    }

    public Optional<DataEntry> find(String dataType, String id) {
        Map<String, DataEntry> entries = types.get(dataType);
        return entries == null ? Optional.empty() : Optional.ofNullable(entries.get(id));
    }

    public Map<String, DataEntry> entries(String dataType) {
        return types.getOrDefault(dataType, Map.of());
    }

    public int reloadCount() {
        return types.values().stream().mapToInt(Map::size).sum();
    }

    public synchronized void clearAndReload(Map<String, Map<String, Map<String, Object>>> snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        Map<String, Map<String, DataEntry>> loaded = new HashMap<>();
        snapshot.forEach((type, entries) -> {
            Objects.requireNonNull(type, "dataType");
            Map<String, DataEntry> loadedEntries = new HashMap<>();
            entries.forEach((id, components) ->
                loadedEntries.put(id, new DataEntry(id, components)));
            loaded.put(type, Map.copyOf(loadedEntries));
        });
        types = Map.copyOf(loaded);
        tags.clear();
        tagCategories.clear();
    }

    public synchronized void reload(Map<String, Map<String, Map<String, Object>>> snapshot,
                                    Map<String, Set<String>> tagSnapshot) {
        clearAndReload(snapshot);
        tags.clear();
        tagCategories.clear();
        tagSnapshot.forEach((tag, values) -> addTag("items", tag, values));
    }

    public void addTag(String namespaceAndName, Collection<String> ids) {
        addTag("items", namespaceAndName, ids);
    }

    public void addTag(String category, String namespaceAndName, Collection<String> ids) {
        Objects.requireNonNull(namespaceAndName, "tag");
        Objects.requireNonNull(category, "category");
        if (!category.matches("[a-z0-9_.-]+"))
            throw new IllegalArgumentException("Invalid Minecraft tag category");
        Set<String> values = Set.copyOf(ids);
        tags.put(namespaceAndName, values);
        tagCategories.computeIfAbsent(category, ignored -> new ConcurrentHashMap<>())
            .put(namespaceAndName, values);
    }

    public Set<String> findTag(String namespaceAndName) {
        return tags.getOrDefault(namespaceAndName, Set.of());
    }

    public void exportMinecraftDataPack(Path outputDir, String namespace) throws java.io.IOException {
        Objects.requireNonNull(outputDir, "outputDir");
        Objects.requireNonNull(namespace, "namespace");
        if (!namespace.matches("[a-z0-9_.-]+"))
            throw new IllegalArgumentException("Invalid Minecraft namespace");
        if (outputDir.getNameCount() == 0)
            throw new IllegalArgumentException("Refusing to export to a filesystem root");
        if (java.nio.file.Files.isSymbolicLink(outputDir))
            throw new SecurityException("Refusing to export through symbolic link");

        java.nio.file.Files.createDirectories(outputDir);
        Path dataRoot = outputDir.resolve("data");
        if (java.nio.file.Files.exists(dataRoot)) {
            try (var paths = java.nio.file.Files.walk(dataRoot)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList())
                    java.nio.file.Files.deleteIfExists(path);
            }
        }
        java.nio.file.Files.createDirectories(dataRoot);
        Path packMetadata = outputDir.resolve("pack.mcmeta");
        if (java.nio.file.Files.isSymbolicLink(packMetadata))
            throw new SecurityException("Refusing to overwrite symbolic link: pack.mcmeta");
        byte[] metadata = "{\"pack\":{\"pack_format\":48,\"description\":\"EDX-Studio exported data\"}}\n"
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (var channel = java.nio.file.Files.newByteChannel(packMetadata,
                java.util.Set.of(java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.WRITE,
                    java.nio.file.LinkOption.NOFOLLOW_LINKS))) {
            channel.write(ByteBuffer.wrap(metadata));
        }

        for (var typeEntries : types.entrySet()) {
            String dataType = typeEntries.getKey();
            String minecraftType = minecraftType(dataType);
            if (minecraftType == null) continue;
            for (var entry : typeEntries.getValue().entrySet()) {
                String id = entry.getKey();
                String[] split = splitId(id, namespace);
                Path target = outputDir.resolve("data").resolve(split[0])
                    .resolve(minecraftType).resolve(split[1] + ".json");
                java.nio.file.Files.createDirectories(target.getParent());
                java.nio.file.Files.writeString(target, toJson(entry.getValue().components()),
                    java.nio.charset.StandardCharsets.UTF_8);
            }
        }

        for (var categoryEntry : tagCategories.entrySet()) {
            for (var tag : categoryEntry.getValue().entrySet()) {
                String[] split = splitId(tag.getKey(), namespace);
                Path target = dataRoot.resolve(split[0])
                    .resolve("tags").resolve(categoryEntry.getKey()).resolve(split[1] + ".json");
                java.nio.file.Files.createDirectories(target.getParent());
                StringBuilder json = new StringBuilder("{\"replace\":false,\"values\":[");
                boolean first = true;
                for (String id : tag.getValue()) {
                    if (!first) json.append(',');
                    first = false;
                    json.append(jsonString(id));
                }
                json.append("]}\n");
                java.nio.file.Files.writeString(target, json,
                    java.nio.charset.StandardCharsets.UTF_8);
            }
        }
    }

    private static String minecraftType(String dataType) {
        return switch (dataType) {
            case "data_item" -> "items";
            case "data_biome" -> "worldgen/biome";
            case "data_loot" -> "loot_table";
            default -> null;
        };
    }

    private static String[] splitId(String id, String fallbackNamespace) {
        if (id == null || id.isBlank())
            throw new IllegalArgumentException("Data or tag ID cannot be blank");
        int separator = id.indexOf(':');
        String namespace;
        String resource;
        if (separator > 0) {
            namespace = id.substring(0, separator);
            resource = id.substring(separator + 1);
        } else {
            namespace = fallbackNamespace;
            resource = id;
        }
        if (!namespace.matches("[a-z0-9_.-]+"))
            throw new IllegalArgumentException("Invalid namespace in ID: " + id);
        if (!resource.matches("[a-z0-9_./-]+")
                || resource.startsWith("/") || resource.endsWith("/") || resource.contains("//"))
            throw new IllegalArgumentException("Invalid resource path in ID: " + id);
        for (String segment : resource.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals(".."))
                throw new IllegalArgumentException("Invalid resource path in ID: " + id);
        }
        return new String[]{namespace, resource};
    }

    private static String toJson(Map<String, Object> components) {
        StringBuilder json = new StringBuilder("{");
        boolean first = true;
        for (var entry : components.entrySet()) {
            if (!first) json.append(',');
            first = false;
            json.append(jsonString(entry.getKey())).append(':');
            appendJson(json, entry.getValue());
        }
        return json.append("}\n").toString();
    }

    private static void appendJson(StringBuilder json, Object value) {
        if (value == null) json.append("null");
        else if (value instanceof Number || value instanceof Boolean) json.append(value);
        else if (value instanceof Iterable<?> iterable) {
            json.append('[');
            boolean first = true;
            for (Object item : iterable) {
                if (!first) json.append(',');
                first = false;
                appendJson(json, item);
            }
            json.append(']');
        } else if (value instanceof Map<?, ?> map) {
            json.append('{');
            boolean first = true;
            for (var entry : map.entrySet()) {
                if (!first) json.append(',');
                first = false;
                json.append(jsonString(String.valueOf(entry.getKey()))).append(':');
                appendJson(json, entry.getValue());
            }
            json.append('}');
        } else {
            json.append(jsonString(String.valueOf(value)));
        }
    }

    private static String jsonString(String value) {
        StringBuilder escaped = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (c < 0x20) escaped.append(String.format("\\u%04x", (int) c));
                    else escaped.append(c);
                }
            }
        }
        return escaped.append("\"").toString();
    }
}
