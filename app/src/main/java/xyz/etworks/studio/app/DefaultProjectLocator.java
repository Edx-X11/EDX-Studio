package xyz.etworks.studio.app;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Locates the editable starter project in a checkout or extracts the packaged template. */
final class DefaultProjectLocator {
    private static final List<String> FILES = List.of(
        "crate.rbis",
        "data/marshintine_data.rbis",
        "scenes/main_world.rbis"
    );

    private DefaultProjectLocator() {}

    static Path locate() throws IOException {
        Path checkout = Path.of("templates", "first-game").toAbsolutePath().normalize();
        if (Files.isDirectory(checkout)) return checkout;

        Path extracted = Files.createTempDirectory("edx-studio-first-game-");
        for (String relative : FILES) {
            String resource = "/templates/first-game/" + relative.replace('\\', '/');
            Path target = extracted.resolve(relative);
            Files.createDirectories(target.getParent());
            try (InputStream input = DefaultProjectLocator.class.getResourceAsStream(resource)) {
                if (input == null) throw new IOException("Missing bundled starter project file: " + resource);
                Files.copy(input, target);
            }
        }
        return extracted;
    }
}
