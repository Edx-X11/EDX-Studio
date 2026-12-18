package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import xyz.etworks.studio.viewport.VoxelChunkEngine.ChunkData;
import xyz.etworks.studio.viewport.VoxelChunkEngine.VoxelChunk;

import java.util.Optional;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;

class VoxelPlayerControllerTest {

    private static VoxelChunk chunk(int cx, int cz) {
        return new VoxelChunk(new ChunkData(cx, cz, new int[VoxelChunkEngine.VOLUME]));
    }

    private static BiFunction<Integer, Integer, VoxelChunk> lookup(VoxelChunk chunk) {
        return (cx, cz) -> cx == 0 && cz == 0 ? chunk : null;
    }

    private static void fill(VoxelChunk chunk, int x0, int x1, int y0, int y1, int z0, int z1, int block) {
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++)
                    chunk.setBlock(x, y, z, block);
    }

    @Test
    void gravityLandsOnSolidTerrain() {
        VoxelChunk chunk = chunk(0, 0);
        fill(chunk, 0, 15, 0, 0, 0, 15, VoxelChunkEngine.BLOCK_STONE);
        VoxelPlayerController player = new VoxelPlayerController(4.5, 3.0, 4.5);

        for (int i = 0; i < 180; i++) {
            player.tick(1.0 / 60.0, false, false, false, false, false, false, lookup(chunk));
        }

        assertEquals(1.0, player.getY(), 1e-6);
        assertTrue(player.isOnGround());
    }

    @Test
    void jumpImpulseClearsAOneBlockLedge() {
        double apex = VoxelPlayerController.JUMP_VELOCITY * VoxelPlayerController.JUMP_VELOCITY
                / (2.0 * Math.abs(VoxelPlayerController.GRAVITY));
        assertTrue(apex >= 1.25, "jump should clear a one-block ledge");

        VoxelChunk chunk = chunk(0, 0);
        fill(chunk, 0, 15, 0, 0, 0, 15, VoxelChunkEngine.BLOCK_STONE);
        VoxelPlayerController player = new VoxelPlayerController(4.5, 1.0, 4.5);
        // Settle on ground first.
        for (int i = 0; i < 5; i++) {
            player.tick(1.0 / 60.0, false, false, false, false, false, false, lookup(chunk));
        }
        double baseY = player.getY();
        player.tick(1.0 / 60.0, false, false, false, false, true, false, lookup(chunk));
        double peak = baseY;
        for (int i = 0; i < 90; i++) {
            player.tick(1.0 / 60.0, false, false, false, false, false, false, lookup(chunk));
            peak = Math.max(peak, player.getY());
        }
        assertTrue(peak >= baseY + 1.25);
    }

    @Test
    void aabbWallCollisionPreventsPassingThroughSolidBlocks() {
        VoxelChunk chunk = chunk(0, 0);
        fill(chunk, 0, 15, 0, 0, 0, 15, VoxelChunkEngine.BLOCK_STONE);
        fill(chunk, 0, 15, 1, 4, 8, 8, VoxelChunkEngine.BLOCK_STONE);
        VoxelPlayerController player = new VoxelPlayerController(4.5, 1.0, 4.5);
        player.look(180.0f, 0.0f); // forward is +Z

        for (int i = 0; i < 120; i++) {
            player.tick(1.0 / 60.0, true, false, false, false, false, false, lookup(chunk));
        }

        assertTrue(player.getZ() < 8.0, "player must stop before the wall at z=8");
        assertTrue(player.getZ() > 4.5, "player should slide up to the wall");
    }

    @Test
    void ddaRaycastReturnsExactBlockAndAdjacentPlacementFace() {
        VoxelChunk chunk = chunk(0, 0);
        chunk.setBlock(8, 2, 11, VoxelChunkEngine.BLOCK_ROSE_CRYSTAL);
        VoxelPlayerController player = new VoxelPlayerController(8.5, 1.0, 8.0);
        player.look(180.0f, 0.0f);

        Optional<VoxelPlayerController.RaycastHit> hit = player.raycastBlock(6.0, lookup(chunk));

        assertTrue(hit.isPresent());
        assertEquals(8, hit.get().blockX());
        assertEquals(2, hit.get().blockY());
        assertEquals(11, hit.get().blockZ());
        assertEquals(10, hit.get().placeZ());
        assertEquals(VoxelChunkEngine.BLOCK_ROSE_CRYSTAL, hit.get().blockId());
        assertTrue(hit.get().distance() > 2.9 && hit.get().distance() < 3.1);
    }

    @Test
    void leftClickBreaksAndRightClickPlacesWithPlayerOverlapRejection() {
        VoxelChunk chunk = chunk(0, 0);
        VoxelPlayerController player = new VoxelPlayerController(8.5, 1.0, 6.0);
        player.look(180.0f, 0.0f);
        BiFunction<Integer, Integer, VoxelChunk> lookup = lookup(chunk);

        chunk.setBlock(8, 2, 9, VoxelChunkEngine.BLOCK_TIMBER_LOG);
        assertTrue(player.breakTargetedBlock(6.0, lookup));
        assertEquals(VoxelChunkEngine.BLOCK_AIR, chunk.getBlock(8, 2, 9));
        assertTrue(chunk.isDirty());

        // Place onto the face of a block two voxels ahead; does not overlap the player.
        chunk.markClean();
        chunk.setBlock(8, 2, 10, VoxelChunkEngine.BLOCK_STONE);
        player.selectSlot(2); // Timber Log
        assertTrue(player.placeSelectedBlock(6.0, lookup));
        assertEquals(VoxelChunkEngine.BLOCK_TIMBER_LOG, chunk.getBlock(8, 2, 9));
        assertTrue(chunk.isDirty());

        // A face adjacent to the player's own AABB must be rejected.
        chunk.setBlock(8, 2, 7, VoxelChunkEngine.BLOCK_STONE);
        chunk.markClean();
        assertFalse(player.placeSelectedBlock(6.0, lookup));
        assertFalse(chunk.isDirty());
    }

    @Test
    void hotbarSelectionClampsAndEmitsFeedback() {
        VoxelPlayerController player = new VoxelPlayerController(0, 1, 0);
        player.selectSlot(99);
        assertEquals(8, player.getSelectedSlot());
        player.selectSlot(-4);
        assertEquals(0, player.getSelectedSlot());
        assertEquals(VoxelChunkEngine.BLOCK_STONE, player.getSelectedBlock());

        var feedback = new java.util.ArrayList<VoxelPlayerController.Feedback>();
        player.setFeedbackListener(feedback::add);
        VoxelChunk chunk = chunk(0, 0);
        fill(chunk, 0, 15, 0, 0, 0, 15, VoxelChunkEngine.BLOCK_STONE);
        for (int i = 0; i < 5; i++) {
            player.tick(1.0 / 60.0, false, false, false, false, false, false, lookup(chunk));
        }
        player.tick(1.0 / 60.0, false, false, false, false, true, false, lookup(chunk));
        assertTrue(feedback.stream().anyMatch(f -> f.kind() == VoxelPlayerController.FeedbackKind.PLAYER_JUMP));
    }
}
