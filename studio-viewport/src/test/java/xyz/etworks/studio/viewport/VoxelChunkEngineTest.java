package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoxelChunkEngineTest {
    @Test
    void generatesDeterministic16x128x16ChunkAndGreedyMeshesWithSeasons() {
        VoxelChunkEngine engine = new VoxelChunkEngine();
        var chunkA = engine.generateChunk(42L, 0, 0);
        var chunkB = engine.generateChunk(42L, 0, 0);
        assertEquals(VoxelChunkEngine.VOLUME, chunkA.blocks().length);
        assertArrayEquals(chunkA.blocks(), chunkB.blocks());
        assertEquals(VoxelChunkEngine.BLOCK_BEDROCK, chunkA.blockAt(0, 0, 0));

        var spring = engine.greedyMesh(chunkA, VoxelChunkEngine.Season.SPRING);
        var autumn = engine.greedyMesh(chunkA, VoxelChunkEngine.Season.AUTUMN);
        assertFalse(spring.quads().isEmpty());
        assertEquals(spring.quads().size(), autumn.quads().size());

        // Greedy meshing should merge faces dramatically vs raw solid block count * 6
        int solidCount = 0;
        for (int b : chunkA.blocks()) if (b != VoxelChunkEngine.BLOCK_AIR) solidCount++;
        assertTrue(spring.quads().size() < solidCount);

        var springGrass = spring.quads().stream().filter(q -> q.blockId() == VoxelChunkEngine.BLOCK_GRASS).findFirst().orElseThrow();
        var autumnGrass = autumn.quads().stream().filter(q -> q.blockId() == VoxelChunkEngine.BLOCK_GRASS).findFirst().orElseThrow();
        assertNotEquals(springGrass.colorRgb()[0], autumnGrass.colorRgb()[0]);
    }
}
