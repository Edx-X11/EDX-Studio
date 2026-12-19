package xyz.etworks.studio.core;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Properties;

/**
 * Small persistent key/value store ({@code settings.properties}) for window layout,
 * theme, last profile and first-run state. A missing or corrupt file means defaults.
 */
public final class StudioSettings {
    private final Path file;
    private final Properties values = new Properties();

    public StudioSettings(Path file) {
        this.file = Objects.requireNonNull(file, "file");
        if (Files.isRegularFile(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                values.load(reader);
            } catch (IOException | IllegalArgumentException corrupt) {
                values.clear();
            }
        }
    }

    public Path file() { return file; }

    public synchronized String get(String key, String fallback) {
        String value = values.getProperty(key);
        return value == null ? fallback : value;
    }

    public synchronized int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(values.getProperty(key, "").trim());
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    public synchronized boolean getBoolean(String key, boolean fallback) {
        String value = values.getProperty(key);
        return value == null ? fallback : Boolean.parseBoolean(value.trim());
    }

    public synchronized void put(String key, Object value) {
        if (value == null) values.remove(key);
        else values.setProperty(key, String.valueOf(value));
    }

    /** Writes atomically; returns false (never throws) when the folder is read-only. */
    public synchronized boolean save() {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                values.store(writer, "EDX-Studio settings");
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }
}
