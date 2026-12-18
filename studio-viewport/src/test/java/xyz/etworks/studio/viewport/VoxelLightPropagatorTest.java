package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import xyz.etworks.studio.viewport.VoxelChunkEngine.ChunkData;
import xyz.etworks.studio.viewport.VoxelChunkEngine.VoxelChunk;

import static org.junit.jupiter.api.Assertions.*;

class VoxelLightPropagatorTest {

    private static VoxelChunk emptyChunk() {
        return new VoxelChunk(new ChunkData(0, 0, new int[VoxelChunkEngine.VOLUME]));
    }

    @Test
    void skyLightFillsOpenColumnsAndStopsAtOpaqueBlocks() {
        VoxelChunk chunk = emptyChunk();
        for (int x = 0; x < VoxelChunkEngine.CHUNK_WIDTH; x++) {
            for (int z = 0; z < VoxelChunkEngine.CHUNK_DEPTH; z++) {
                chunk.setBlock(x, 60, z, VoxelChunkEngine.BLOCK_STONE);
            }
        }

        var light = new VoxelLightPropagator().computeChunkLighting(chunk);

        assertEquals(VoxelLightPropagator.MAX_LIGHT, light.getSkyLight(4, 61, 4));
        assertEquals(0, light.getSkyLight(4, 60, 4));
        assertEquals(0, light.getSkyLight(4, 59, 4));
    }

    @Test
    void emissiveBlocksFloodDeterministicallyAndWarmShadeDominatesAtNight() {
        VoxelChunk chunk = emptyChunk();
        chunk.setBlock(4, 2, 4, VoxelChunkEngine.BLOCK_TORCH);

        VoxelLightPropagator propagator = new VoxelLightPropagator();
        var light = propagator.computeChunkLighting(chunk);
        var again = propagator.computeChunkLighting(chunk);

        assertEquals(15, light.getBlockLight(4, 2, 4));
        assertEquals(14, light.getBlockLight(4, 3, 4));
        assertEquals(13, light.getBlockLight(4, 4, 4));
        assertEquals(light.getBlockLight(4, 3, 4), again.getBlockLight(4, 3, 4));
        assertEquals(VoxelLightPropagator.MAX_LIGHT, VoxelLightPropagator.getBlockEmission(VoxelChunkEngine.BLOCK_TORCH));
        assertEquals(0, VoxelLightPropagator.getBlockEmission(VoxelChunkEngine.BLOCK_STONE));
        assertEquals(0, VoxelLightPropagator.getLightOpacity(VoxelChunkEngine.BLOCK_AIR));
        assertEquals(15, VoxelLightPropagator.getLightOpacity(VoxelChunkEngine.BLOCK_STONE));

        int shaded = light.shadeBlockColor(0xFF808080, 4, 2, 4, 0.0f);
        int r = (shaded >>> 16) & 0xFF;
        int b = shaded & 0xFF;
        assertEquals(0xFF000000, shaded & 0xFF000000);
        assertTrue(r > b, "block light should warm the rose-tinted block color");
        assertTrue(light.getCombinedBrightness(4, 2, 4, 1.0f) > 0.9f);
    }
}
