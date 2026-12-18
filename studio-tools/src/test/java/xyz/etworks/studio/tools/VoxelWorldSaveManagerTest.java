package xyz.etworks.studio.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xyz.etworks.studio.viewport.VoxelChunkEngine;

import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class VoxelWorldSaveManagerTest {
    @TempDir Path temp;

    @Test
    void savesAndLoadsWorldToRbicrateWithRleRegionsAndLevelRbiNbt() throws Exception {
        VoxelChunkEngine engine = new VoxelChunkEngine();
        var chunk0 = engine.generateChunk(777L, 0, 0);
        var chunk1 = engine.generateChunk(777L, 1, -1);
        var world = new VoxelWorldSaveManager.WorldSave(
            "Marshintine Valley", 777L, VoxelChunkEngine.Season.AUTUMN, 8, 70, 8, List.of(chunk0, chunk1));

        Path crate = temp.resolve("marshintine.rbicrate");
        VoxelWorldSaveManager manager = new VoxelWorldSaveManager();
        manager.save(world, crate);

        try (ZipFile zip = new ZipFile(crate.toFile())) {
            assertNotNull(zip.getEntry("level.rbinbt"));
            assertNotNull(zip.getEntry("manifest.sha256"));
            assertNotNull(zip.getEntry("region/r.0.0.rbinbt"));
            assertNotNull(zip.getEntry("region/r.0.-1.rbinbt"));
        }

        var loaded = manager.load(crate);
        assertEquals("Marshintine Valley", loaded.levelName());
        assertEquals(777L, loaded.seed());
        assertEquals(VoxelChunkEngine.Season.AUTUMN, loaded.season());
        assertEquals(2, loaded.chunks().size());
        assertArrayEquals(chunk0.blocks(), loaded.chunks().stream().filter(c -> c.chunkX() == 0).findFirst().orElseThrow().blocks());
        assertArrayEquals(chunk1.blocks(), loaded.chunks().stream().filter(c -> c.chunkX() == 1).findFirst().orElseThrow().blocks());
    }
}
