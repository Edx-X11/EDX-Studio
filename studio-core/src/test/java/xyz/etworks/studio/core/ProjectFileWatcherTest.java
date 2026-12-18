package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ProjectFileWatcherTest {
    @TempDir Path temp;

    @Test
    void eventsAreDebouncedFor250Milliseconds() throws Exception {
        long[] clock = {0L};
        List<Set<Path>> changes = new ArrayList<>();
        Path script = temp.resolve("demo.rbis").toAbsolutePath().normalize();

        try (ProjectFileWatcher watcher = new ProjectFileWatcher(
                temp, ProjectFileWatcher.DEFAULT_DEBOUNCE_MILLIS, changes::add, () -> clock[0])) {
            assertEquals(ProjectFileWatcher.DEFAULT_DEBOUNCE_MILLIS, 250L);
            Files.writeString(script, "// v1\n");

            watcher.recordChange(script);
            assertEquals(0, watcher.pollEvents(), "same-tick edits must be coalesced");

            clock[0] = 249L * 1_000_000L;
            assertEquals(0, watcher.pollEvents());

            clock[0] = 250L * 1_000_000L;
            assertEquals(1, watcher.pollEvents());
            assertEquals(List.of(Set.of(script)), changes);
        }
    }

    @Test
    void unrelatedFilesAreIgnoredAndFlushNowDispatches() throws Exception {
        long[] clock = {0L};
        List<Set<Path>> changes = new ArrayList<>();
        try (ProjectFileWatcher watcher = new ProjectFileWatcher(temp, 250L, changes::add, () -> clock[0])) {
            watcher.recordChange(temp.resolve("notes.txt"));
            assertEquals(0, watcher.flushNow());

            Path nbt = temp.resolve("region.rbinbt").toAbsolutePath().normalize();
            watcher.recordChange(nbt);
            clock[0] = 999L * 1_000_000L;
            assertEquals(1, watcher.flushNow());
            assertEquals(Set.of(nbt), changes.get(0));
        }
    }
}
