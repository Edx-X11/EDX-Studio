package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioPaths;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Finds the starter project. In a source checkout it is {@code templates/first-game}; in an
 * installed build the bundled template is copied once into the user's projects folder
 * ({@code Documents/EDX-Studio Projects/first-game}) so edits survive restarts. Existing files
 * are never overwritten.
 */
final class DefaultProjectLocator {
    static final List<String> FILES = List.of(
        "crate.rbis",
        "data/marshintine_data.rbis",
        "scenes/main_world.rbis",
        "scripts/marshintine_voxel_test.rbis"
    );

    private DefaultProjectLocator() {}

    static Path locate() throws IOException {
        Path checkout = findCheckoutTemplate(Path.of("").toAbsolutePath().normalize());
        if (checkout != null) return checkout;
        Path persistent = StudioPaths.current().starterProjectDir();
        try {
            copyTemplateInto(persistent, false);
            return persistent;
        } catch (IOException readOnly) {
            Path extracted = Files.createTempDirectory("edx-studio-first-game-");
            copyTemplateInto(extracted, false);
            return extracted;
        }
    }

    static Path findCheckoutTemplate(Path start) {
        Path base = start;
        for (int up = 0; up < 3 && base != null; up++) {
            Path candidate = base.resolve("templates").resolve("first-game").normalize();
            if (Files.isDirectory(candidate) && Files.isRegularFile(candidate.resolve("crate.rbis"))) {
                return candidate;
            }
            base = base.getParent();
        }
        return null;
    }

    /**
     * Copies the bundled First Game template. With {@code requireEmpty} the target must not
     * already contain files (used by "New project from template"); otherwise only missing
     * files are added.
     */
    static Path copyTemplateInto(Path target, boolean requireEmpty) throws IOException {
        Path root = target.toAbsolutePath().normalize();
        if (requireEmpty && Files.isDirectory(root)) {
            try (var entries = Files.list(root)) {
                if (entries.findAny().isPresent()) {
                    throw new java.nio.file.DirectoryNotEmptyException(root.toString());
                }
            }
        }
        Files.createDirectories(root);
        for (String relative : FILES) {
            Path file = root.resolve(relative);
            if (Files.exists(file)) continue;
            String resource = "/templates/first-game/" + relative;
            try (InputStream input = DefaultProjectLocator.class.getResourceAsStream(resource)) {
                if (input == null) throw new IOException("Missing bundled starter project file: " + resource);
                Files.createDirectories(file.getParent());
                Files.copy(input, file);
            }
        }
        return root;
    }

    /** Picks {@code base/name}, {@code base/name-2}, … — the first that does not exist yet. */
    static Path nextFreeFolder(Path base, String name) {
        Path candidate = base.resolve(name);
        for (int n = 2; Files.exists(candidate) && n < 1000; n++) candidate = base.resolve(name + "-" + n);
        return candidate;
    }
}
