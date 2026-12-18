package xyz.etworks.studio.data;

import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.Set;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class DataRegistryTest {
    @Test
    void registersImmutableAndReloads() {
        var registry = new DataRegistry();
        var components = new java.util.HashMap<String, Object>();
        components.put("durability", 750);
        registry.register("data_item", "rbi:rose_blade", components);
        components.put("durability", 1);
        assertEquals(750, registry.find("data_item", "rbi:rose_blade").orElseThrow().components().get("durability"));
        registry.clearAndReload(Map.of("data_biome", Map.of("rbi:marshintine",
            Map.of("temperature", 0.65))));
        assertTrue(registry.find("data_item", "rbi:rose_blade").isEmpty());
        assertTrue(registry.find("data_biome", "rbi:marshintine").isPresent());
    }

    @Test
    void exportsMinecraftDatapackAndTags(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        var registry = new DataRegistry();
        registry.register("data_item", "rbi:rose_blade", Map.of("durability", 750));
        registry.register("data_biome", "rbi:marshintine",
            Map.of("temperature", 0.65, "downfall", 0.8));
        registry.addTag("rbi:blades", Set.of("rbi:rose_blade"));

        Path output = temp.resolve("pack");
        registry.exportMinecraftDataPack(output, "rbi");

        assertTrue(java.nio.file.Files.isRegularFile(output.resolve("pack.mcmeta")));
        assertTrue(java.nio.file.Files.isRegularFile(output.resolve(
            "data/rbi/items/rose_blade.json")));
        assertTrue(java.nio.file.Files.isRegularFile(output.resolve(
            "data/rbi/worldgen/biome/marshintine.json")));
        assertTrue(java.nio.file.Files.isRegularFile(output.resolve(
            "data/rbi/tags/items/blades.json")));
    }

    @Test
    void removesStaleExportFiles(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        var registry = new DataRegistry();
        registry.register("data_item", "rbi:old", Map.of("durability", 1));
        Path output = temp.resolve("pack");
        registry.exportMinecraftDataPack(output, "rbi");
        assertTrue(java.nio.file.Files.isRegularFile(output.resolve("data/rbi/items/old.json")));

        registry.clearAndReload(Map.of());
        registry.exportMinecraftDataPack(output, "rbi");
        assertFalse(java.nio.file.Files.exists(output.resolve("data/rbi/items/old.json")));
    }

    @Test
    void rejectsTraversalInDataIds(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        var registry = new DataRegistry();
        registry.register("data_item", "../../outside", Map.of("durability", 1));
        assertThrows(IllegalArgumentException.class,
            () -> registry.exportMinecraftDataPack(temp.resolve("pack"), "rbi"));
    }

    @Test
    void rejectsPackMetadataSymlink(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        var registry = new DataRegistry();
        Path output = temp.resolve("pack");
        java.nio.file.Files.createDirectories(output);
        Path outside = temp.resolve("outside.txt");
        java.nio.file.Files.writeString(outside, "safe");
        try {
            java.nio.file.Files.createSymbolicLink(output.resolve("pack.mcmeta"), outside);
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException exception) {
            return;
        }

        assertThrows(SecurityException.class,
            () -> registry.exportMinecraftDataPack(output, "rbi"));
        assertEquals("safe", java.nio.file.Files.readString(outside));
    }
}
