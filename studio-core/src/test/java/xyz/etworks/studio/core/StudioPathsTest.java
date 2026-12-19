package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StudioPathsTest {
    @TempDir Path home;

    private static OsPlatform os(String name) { return OsPlatform.detect(name, "amd64", Map.of()); }

    @Test void followsEachOperatingSystemsConvention() {
        Path appData = home.resolve("AppData").resolve("Roaming");
        StudioPaths windows = StudioPaths.resolve(os("Windows 11"), Map.of("APPDATA", appData.toString()), home.toString(), "");
        assertEquals(appData.resolve("EDX-Studio").toAbsolutePath().normalize(), windows.configDir());

        StudioPaths mac = StudioPaths.resolve(os("Mac OS X"), Map.of(), home.toString(), "");
        assertEquals(home.resolve("Library/Application Support/EDX-Studio").toAbsolutePath().normalize(), mac.configDir());

        StudioPaths linux = StudioPaths.resolve(os("Linux"), Map.of(), home.toString(), "");
        assertEquals(home.resolve(".config/edx-studio").toAbsolutePath().normalize(), linux.configDir());

        Path xdg = home.resolve("xdg");
        StudioPaths freebsd = StudioPaths.resolve(os("FreeBSD"), Map.of("XDG_CONFIG_HOME", xdg.toString()), home.toString(), "");
        assertEquals(xdg.resolve("edx-studio").toAbsolutePath().normalize(), freebsd.configDir());
    }

    @Test void relativeXdgConfigHomeIsIgnoredAsTheSpecRequires() {
        StudioPaths linux = StudioPaths.resolve(os("Linux"), Map.of("XDG_CONFIG_HOME", "relative/dir"), home.toString(), "");
        assertEquals(home.resolve(".config/edx-studio").toAbsolutePath().normalize(), linux.configDir());
    }

    @Test void portableOverrideWinsAndPathsWithSpacesWork() throws Exception {
        Path portable = home.resolve("My Stick/EDX Studio Data");
        StudioPaths fromEnv = StudioPaths.resolve(os("Windows 10"), Map.of("EDX_STUDIO_HOME", portable.toString()), home.toString(), "");
        assertEquals(portable.toAbsolutePath().normalize(), fromEnv.configDir());
        StudioPaths fromProperty = StudioPaths.resolve(os("Linux"), Map.of("EDX_STUDIO_HOME", "/ignored"), home.toString(), portable.toString());
        assertEquals(portable.toAbsolutePath().normalize(), fromProperty.configDir());
        assertTrue(StudioPaths.ensureWritable(fromProperty.configDir()));
        assertTrue(Files.isDirectory(fromProperty.configDir()));
        assertEquals("settings.properties", fromProperty.settingsFile().getFileName().toString());
    }

    @Test void projectsGoToDocumentsWhenItExists() throws Exception {
        assertEquals(home.resolve("EDX-Studio Projects").toAbsolutePath().normalize(),
            StudioPaths.resolve(os("Linux"), Map.of(), home.toString(), "").projectsDir());
        Files.createDirectories(home.resolve("Documents"));
        StudioPaths paths = StudioPaths.resolve(os("Linux"), Map.of(), home.toString(), "");
        assertEquals(home.resolve("Documents/EDX-Studio Projects").toAbsolutePath().normalize(), paths.projectsDir());
        assertEquals(paths.projectsDir().resolve("first-game"), paths.starterProjectDir());
    }
}
