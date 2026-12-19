package xyz.etworks.studio.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Most-recently-opened project folders, stored one absolute path per UTF-8 line. */
public final class RecentProjects {
    public static final int MAX_ENTRIES = 10;
    private final Path file;

    public RecentProjects(Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    /** Recent folders that still exist, newest first. Unreadable or malformed lines are ignored. */
    public List<Path> list() {
        List<Path> result = new ArrayList<>();
        for (Path path : readAll()) if (Files.isDirectory(path)) result.add(path);
        return List.copyOf(result);
    }

    /** Moves {@code project} to the top of the list; failures to save are not fatal. */
    public boolean remember(Path project) {
        if (project == null) return false;
        Path normalized = project.toAbsolutePath().normalize();
        List<Path> entries = new ArrayList<>(readAll());
        entries.removeIf(existing -> existing.equals(normalized));
        entries.addFirst(normalized);
        while (entries.size() > MAX_ENTRIES) entries.removeLast();
        return write(entries);
    }

    public boolean forget(Path project) {
        if (project == null) return false;
        Path normalized = project.toAbsolutePath().normalize();
        List<Path> entries = new ArrayList<>(readAll());
        return entries.removeIf(existing -> existing.equals(normalized)) && write(entries);
    }

    private List<Path> readAll() {
        if (!Files.isRegularFile(file)) return List.of();
        List<Path> paths = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String trimmed = line.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
                try {
                    Path path = Path.of(trimmed).toAbsolutePath().normalize();
                    if (!paths.contains(path)) paths.add(path);
                } catch (InvalidPathException ignored) {
                    // A path written on another OS (shared settings folder) is skipped.
                }
            }
        } catch (IOException | RuntimeException unreadable) {
            return List.of();
        }
        return paths;
    }

    private boolean write(List<Path> entries) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            StringBuilder out = new StringBuilder("# EDX-Studio recent projects (newest first)\n");
            for (Path entry : entries) out.append(entry).append('\n');
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, out, StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }
}
