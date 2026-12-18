package xyz.etworks.studio.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class FirstGameRuntimeTest {
    @Test void parsesTemplateAndAdvancesPlayTicks() throws Exception {
        Path project = Path.of("../templates/first-game");
        var runtime = new FirstGameRuntime(project);
        assertEquals("main_world", runtime.snapshot().scene());
        assertTrue(runtime.registry().find("data_item", "rbi:rose_blade").isPresent());
        assertFalse(runtime.tick().playing());
        runtime.start();
        for (int i = 0; i < 360; i++) runtime.tick();
        assertEquals(360, runtime.snapshot().ticks());
        assertTrue(runtime.interact());
        assertEquals(10, runtime.snapshot().score());
        assertTrue(runtime.snapshot().smithRoutine().contains("anvil"));
    }

    @Test void reloadHotSwapsFileChanges(@TempDir Path project) throws Exception {
        Path data = project.resolve("data"); Files.createDirectories(data);
        Path file = data.resolve("items.rbis");
        Files.writeString(file, "data_item \"rbi:hammer\" {\n damage: 5\n}\n");
        var runtime = new FirstGameRuntime(project); runtime.start();
        Files.writeString(file, "data_item \"rbi:hammer\" {\n damage: 12\n}\n");
        var snapshot = runtime.reload();
        assertEquals(12.0, runtime.registry().find("data_item", "rbi:hammer").orElseThrow().components().get("damage"));
        assertTrue(snapshot.playing());
    }
}
