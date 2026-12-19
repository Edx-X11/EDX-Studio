package xyz.etworks.studio.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** The version stamped into the build by Gradle ({@code releaseVersion} in gradle.properties). */
public final class StudioVersion {
    private static final String VERSION = load();

    private StudioVersion() {}

    public static String current() { return VERSION; }

    /** {@code "EDX-Studio 0.6.0"} style label for titles and logs. */
    public static String label() { return "EDX-Studio " + VERSION; }

    private static String load() {
        try (InputStream in = StudioVersion.class.getResourceAsStream("version.properties")) {
            if (in == null) return "dev";
            Properties properties = new Properties();
            properties.load(in);
            String value = properties.getProperty("version", "dev").trim();
            return value.isEmpty() || value.contains("${") ? "dev" : value;
        } catch (IOException | IllegalArgumentException unreadable) {
            return "dev";
        }
    }
}
