package xyz.etworks.studio.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * Per-user folders, following each operating system's own convention.
 *
 * <ul>
 *   <li>Windows: {@code %APPDATA%\EDX-Studio}</li>
 *   <li>macOS: {@code ~/Library/Application Support/EDX-Studio}</li>
 *   <li>Linux and BSD: {@code $XDG_CONFIG_HOME/edx-studio}, else {@code ~/.config/edx-studio}</li>
 * </ul>
 *
 * <p>{@code EDX_STUDIO_HOME} (environment) or {@code -Dedx.studio.home} overrides the settings
 * folder for portable installs. Projects go to {@code Documents/EDX-Studio Projects} when a
 * Documents folder exists, otherwise to {@code ~/EDX-Studio Projects}.</p>
 */
public record StudioPaths(Path configDir, Path projectsDir) {
    public StudioPaths {
        Objects.requireNonNull(configDir, "configDir");
        Objects.requireNonNull(projectsDir, "projectsDir");
    }

    public static StudioPaths current() {
        return resolve(OsPlatform.current(), System.getenv(), System.getProperty("user.home", "."),
            System.getProperty("edx.studio.home", ""));
    }

    public static StudioPaths resolve(OsPlatform platform, Map<String, String> env, String userHome, String override) {
        Map<String, String> environment = env == null ? Map.of() : env;
        Path home = safePath(userHome, Path.of("."));
        Path config;
        String explicit = firstNonBlank(override, environment.get("EDX_STUDIO_HOME"));
        if (explicit != null) {
            config = safePath(explicit, home.resolve(".edx-studio"));
        } else {
            config = switch (platform.family()) {
                case WINDOWS -> {
                    String appData = environment.get("APPDATA");
                    Path base = appData == null || appData.isBlank()
                        ? home.resolve("AppData").resolve("Roaming") : safePath(appData, home.resolve("AppData").resolve("Roaming"));
                    yield base.resolve("EDX-Studio");
                }
                case MACOS -> home.resolve("Library").resolve("Application Support").resolve("EDX-Studio");
                default -> {
                    String xdg = environment.get("XDG_CONFIG_HOME");
                    Path base = xdg == null || xdg.isBlank() || !safePath(xdg, home).isAbsolute()
                        ? home.resolve(".config") : safePath(xdg, home.resolve(".config"));
                    yield base.resolve("edx-studio");
                }
            };
        }
        Path documents = home.resolve("Documents");
        Path projects = (Files.isDirectory(documents) ? documents : home).resolve("EDX-Studio Projects");
        return new StudioPaths(config.toAbsolutePath().normalize(), projects.toAbsolutePath().normalize());
    }

    public Path settingsFile() { return configDir.resolve("settings.properties"); }
    public Path recentProjectsFile() { return configDir.resolve("recent-projects.txt"); }
    public Path logsDir() { return configDir.resolve("logs"); }
    public Path starterProjectDir() { return projectsDir.resolve("first-game"); }

    /** Creates the folder when missing and reports whether the user can write to it. */
    public static boolean ensureWritable(Path dir) {
        try {
            Files.createDirectories(dir);
            Path probe = Files.createTempFile(dir, ".edx-write-", ".tmp");
            Files.deleteIfExists(probe);
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a.trim();
        if (b != null && !b.isBlank()) return b.trim();
        return null;
    }

    private static Path safePath(String value, Path fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Path.of(value.trim());
        } catch (InvalidPathException invalid) {
            return fallback;
        }
    }
}
