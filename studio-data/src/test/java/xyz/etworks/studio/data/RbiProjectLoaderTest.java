package xyz.etworks.studio.data;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class RbiProjectLoaderTest {
    @Test void parsesBundledItemsBiomeAndScene() throws Exception {
        var loaded = new RbiProjectLoader().load(Path.of("../templates/first-game"));
        assertEquals("main_world", loaded.sceneName());
        assertEquals("#18131D", loaded.background());
        assertEquals("EDX-Studio first game", loaded.startupMessage());
        assertEquals(4, loaded.entities().size());
        assertEquals(750.0, ((Number)((java.util.Map<?, ?>)loaded.data().get("data_item").get("rbi:rose_blade").get("Durability")).get("max")).doubleValue());
        assertEquals(0.8, loaded.data().get("data_biome").get("rbi:marshintine_meadow").get("downfall"));
    }
}
