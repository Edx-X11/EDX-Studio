package xyz.etworks.studio.data;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Parses the project data and scene declaration subset used by the first-game template. */
public final class RbiProjectLoader {
    private static final Pattern DATA_BLOCK = Pattern.compile("(?m)\\b(data_(?:item|biome|loot))\\s+\"([^\"]+)\"\\s*\\{");
    private static final Pattern SCENE = Pattern.compile("(?m)\\bscene\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\{");
    private static final Pattern FIELD = Pattern.compile("(?m)^\\s*([A-Za-z_][A-Za-z0-9_.]*)\\s*:\\s*(?:\"((?:\\\\.|[^\"\\\\])*)\"|(-?\\d+(?:\\.\\d+)?(?:[fFdD])?)|(true|false|null))");
    private static final Pattern COMPONENT = Pattern.compile("([A-Z][A-Za-z0-9_]*)\\s*\\(([^)]*)\\)");
    private static final Pattern PARAMETER = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*:\\s*(\"(?:\\\\.|[^\"\\\\])*\"|-?\\d+(?:\\.\\d+)?|true|false)");

    public record LoadedProject(Map<String, Map<String, Map<String, Object>>> data,
                                String sceneName, String background, String startupMessage,
                                List<String> entities) {
        public LoadedProject {
            data = deepCopy(data);
            entities = List.copyOf(entities);
        }
        private static Map<String, Map<String, Map<String, Object>>> deepCopy(Map<String, Map<String, Map<String, Object>>> source) {
            Map<String, Map<String, Map<String, Object>>> result = new LinkedHashMap<>();
            source.forEach((type, entries) -> {
                Map<String, Map<String, Object>> copied = new LinkedHashMap<>();
                entries.forEach((id, values) -> copied.put(id, Map.copyOf(values)));
                result.put(type, Map.copyOf(copied));
            });
            return Map.copyOf(result);
        }
    }

    public LoadedProject load(Path projectRoot) throws IOException {
        if (projectRoot == null) throw new IllegalArgumentException("Project path is required");
        Map<String, Map<String, Map<String, Object>>> data = new LinkedHashMap<>();
        Path dataDir = projectRoot.resolve("data");
        if (Files.isDirectory(dataDir)) {
            try (Stream<Path> paths = Files.walk(dataDir)) {
                for (Path path : paths.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".rbis")).sorted().toList())
                    parseData(Files.readString(path, StandardCharsets.UTF_8), data);
            }
        }
        String sceneName = "main_world", background = "#18131D", message = "EDX-Studio first game";
        List<String> entities = new ArrayList<>();
        Path scenes = projectRoot.resolve("scenes");
        if (Files.isDirectory(scenes)) {
            try (Stream<Path> paths = Files.walk(scenes)) {
                for (Path path : paths.filter(p -> Files.isRegularFile(p) && p.toString().endsWith(".rbis")).sorted().toList()) {
                    String source = Files.readString(path, StandardCharsets.UTF_8);
                    Matcher scene = SCENE.matcher(source);
                    if (scene.find()) {
                        sceneName = scene.group(1);
                        int open = source.indexOf('{', scene.start());
                        String block = source.substring(open + 1, findClosingBrace(source, open));
                        Matcher bg = Pattern.compile("(?m)\\bbackground\\s*:\\s*(#[0-9a-fA-F]{6})").matcher(block);
                        if (bg.find()) background = bg.group(1);
                        Matcher startMessage = Pattern.compile("(?m)\\bprint\\s+\"((?:\\\\.|[^\"\\\\])*)\"").matcher(block);
                        if (startMessage.find()) message = unescape(startMessage.group(1));
                        Matcher entity = Pattern.compile("(?m)\\bentity\\s+\"?([^\"\\r\\n]+)\"?").matcher(block);
                        while (entity.find()) entities.add(entity.group(1).trim());
                    }
                }
            }
        }
        if (entities.isEmpty()) entities.addAll(List.of("Terrain", "Rose Shrine", "Village Anvil", "Player"));
        return new LoadedProject(data, sceneName, background, message, entities);
    }

    public LoadedProject reload(Path projectRoot, DataRegistry registry) throws IOException {
        LoadedProject loaded = load(projectRoot);
        registry.clearAndReload(loaded.data());
        return loaded;
    }

    private static void parseData(String source, Map<String, Map<String, Map<String, Object>>> target) {
        Matcher header = DATA_BLOCK.matcher(source);
        while (header.find()) {
            int open = source.indexOf('{', header.start());
            int close = findClosingBrace(source, open);
            String block = source.substring(open + 1, close);
            Map<String, Object> values = new LinkedHashMap<>();
            Matcher fields = FIELD.matcher(block);
            while (fields.find()) {
                String key = fields.group(1);
                if (key.equals("components")) continue;
                values.put(key, parseValue(fields.group(2), fields.group(3), fields.group(4)));
            }
            Matcher component = COMPONENT.matcher(block);
            while (component.find()) {
                Map<String, Object> parameters = new LinkedHashMap<>();
                Matcher parameter = PARAMETER.matcher(component.group(2));
                while (parameter.find()) parameters.put(parameter.group(1), parseScalar(parameter.group(2)));
                values.put(component.group(1), Map.copyOf(parameters));
            }
            target.computeIfAbsent(header.group(1), ignored -> new LinkedHashMap<>()).put(header.group(2), Map.copyOf(values));
        }
    }

    private static Object parseValue(String text, String numeric, String bool) {
        if (text != null) return unescape(text);
        if (numeric != null) return parseNumber(numeric);
        if (bool != null) return switch (bool) { case "true" -> true; case "false" -> false; default -> null; };
        return null;
    }
    private static Object parseScalar(String value) {
        if (value.startsWith("\"")) return unescape(value.substring(1, value.length() - 1));
        if (value.equals("true")) return true;
        if (value.equals("false")) return false;
        return parseNumber(value);
    }
    private static Number parseNumber(String value) {
        String clean = value.replaceAll("[fFdD]$", "");
        return clean.contains(".") ? Double.parseDouble(clean) : Long.parseLong(clean);
    }
    private static String unescape(String value) { return value.replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\"); }
    private static int findClosingBrace(String source, int open) {
        int depth = 0; boolean string = false, escaped = false;
        for (int i = open; i < source.length(); i++) {
            char c = source.charAt(i);
            if (string) { if (escaped) escaped = false; else if (c == '\\') escaped = true; else if (c == '"') string = false; continue; }
            if (c == '"') string = true;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        throw new IllegalArgumentException("Unclosed RBIScript block at offset " + open);
    }
}
