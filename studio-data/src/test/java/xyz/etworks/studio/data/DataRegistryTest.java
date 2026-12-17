package xyz.etworks.studio.data;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class DataRegistryTest {
    @Test
    void registersImmutableAndReloads() {
        var registry = new DataRegistry();
        registry.register("data_item", "rbi:rose_blade", Map.of("durability", 750));
        assertEquals(750, registry.find("data_item", "rbi:rose_blade").orElseThrow().components().get("durability"));
        registry.clearAndReload(Map.of("data_biome", Map.of("rbi:marshintine",
            Map.of("temperature", 0.65))));
        assertTrue(registry.find("data_item", "rbi:rose_blade").isEmpty());
        assertTrue(registry.find("data_biome", "rbi:marshintine").isPresent());
    }
}
