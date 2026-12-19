package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecentProjectsAndSettingsTest {
    @TempDir Path temp;

    @Test void recentProjectsAreNewestFirstDeduplicatedCappedAndSkipMissingFolders() throws Exception {
        RecentProjects recent = new RecentProjects(temp.resolve("config with spaces/recent-projects.txt"));
        assertTrue(recent.list().isEmpty());
        Path a = Files.createDirectories(temp.resolve("Project A"));
        Path b = Files.createDirectories(temp.resolve("project-b"));
        assertTrue(recent.remember(a));
        assertTrue(recent.remember(b));
        assertTrue(recent.remember(a));
        assertEquals(List.of(a.toAbsolutePath().normalize(), b.toAbsolutePath().normalize()), recent.list());

        Files.delete(b);
        assertEquals(List.of(a.toAbsolutePath().normalize()), recent.list());

        for (int i = 0; i < 15; i++) recent.remember(Files.createDirectories(temp.resolve("p" + i)));
        assertEquals(RecentProjects.MAX_ENTRIES, recent.list().size());
        assertEquals(temp.resolve("p14").toAbsolutePath().normalize(), recent.list().getFirst());
        assertTrue(recent.forget(temp.resolve("p14")));
        assertFalse(recent.list().contains(temp.resolve("p14").toAbsolutePath().normalize()));
    }

    @Test void recentProjectsIgnoreCorruptLines() throws Exception {
        Path file = temp.resolve("recent.txt");
        Path good = Files.createDirectories(temp.resolve("good"));
        Files.writeString(file, "# comment\n\n\u0000broken\n" + good + "\n");
        assertEquals(List.of(good.toAbsolutePath().normalize()), new RecentProjects(file).list());
    }

    @Test void settingsRoundTripAndSurviveCorruption() throws Exception {
        Path file = temp.resolve("cfg/settings.properties");
        StudioSettings settings = new StudioSettings(file);
        assertEquals(7, settings.getInt("window.width", 7));
        settings.put("window.width", 1280);
        settings.put("theme", "dawn");
        settings.put("firstRunComplete", true);
        settings.put("lastProject", "C:\\Users\\M\u00e4ddie\\Rose Project");
        assertTrue(settings.save());

        StudioSettings reloaded = new StudioSettings(file);
        assertEquals(1280, reloaded.getInt("window.width", 0));
        assertEquals("dawn", reloaded.get("theme", "dark"));
        assertTrue(reloaded.getBoolean("firstRunComplete", false));
        assertEquals("C:\\Users\\M\u00e4ddie\\Rose Project", reloaded.get("lastProject", ""));

        settings.put("theme", null);
        assertEquals("dark", settings.get("theme", "dark"));
        Files.writeString(file, "window.width=not-a-number\n");
        assertEquals(5, new StudioSettings(file).getInt("window.width", 5));
    }
}
