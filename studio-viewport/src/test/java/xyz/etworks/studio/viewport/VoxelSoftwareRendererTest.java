package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import xyz.etworks.studio.viewport.VoxelChunkEngine.ChunkData;
import xyz.etworks.studio.viewport.VoxelChunkEngine.Season;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VoxelSoftwareRendererTest {
    private static final int W = 160, H = 100;

    /** A chunk with a grass floor at y = 0, and optionally one stone block. */
    private static ChunkData floor(int cx, int cz, int[] stoneAt) {
        int[] blocks = new int[VoxelChunkEngine.VOLUME];
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) blocks[ChunkData.index(x, 0, z)] = VoxelChunkEngine.BLOCK_GRASS;
        if (stoneAt != null) blocks[ChunkData.index(stoneAt[0], stoneAt[1], stoneAt[2])] = VoxelChunkEngine.BLOCK_STONE;
        return new ChunkData(cx, cz, blocks);
    }

    private static int[] render(ChunkData chunk, float yaw, float pitch) {
        VoxelSoftwareRenderer renderer = new VoxelSoftwareRenderer();
        renderer.setSky(0x0000FF, 0x8080FF, 0x000000);
        int[] pixels = new int[W * H];
        renderer.render(pixels, W, H, new VoxelSoftwareRenderer.Camera(8.5, 2.62, 8.5, yaw, pitch, 75f),
            List.of(VoxelSoftwareRenderer.prepare(new VoxelChunkEngine().greedyMesh(chunk, Season.SPRING))), List.of());
        return pixels;
    }

    private static boolean greenish(int rgb) { return ((rgb >> 8) & 255) > ((rgb >> 16) & 255) + 20 && ((rgb >> 8) & 255) > (rgb & 255) + 20; }
    private static boolean greyish(int rgb) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        return Math.abs(r - g) < 16 && Math.abs(g - b) < 24 && r > 40;
    }

    @Test
    void skyAboveAndGroundBelow() {
        int[] px = render(floor(0, 0, null), 0f, 0f);
        int top = px[2 * W + W / 2], bottom = px[(H - 3) * W + W / 2];
        assertTrue((top & 255) > 200 && ((top >> 16) & 255) < 120, "the top of the picture is sky");
        assertTrue(greenish(bottom), "the bottom of the picture is the grass floor, not " + Integer.toHexString(bottom));
    }

    @Test
    void lookingDownShowsOnlyGroundAndUpOnlySky() {
        int[] down = render(floor(0, 0, null), 0f, -89f);
        assertTrue(greenish(down[H / 2 * W + W / 2]));
        int[] up = render(floor(0, 0, null), 0f, 89f);
        for (int i = 0; i < up.length; i += 37) assertFalse(greenish(up[i]), "no ground when looking straight up");
    }

    @Test
    void aBlockAheadCoversTheCrosshairAndHidesWhatIsBehindIt() {
        // yaw 0 looks along -Z: a stone block two blocks ahead at eye height
        int[] px = render(floor(0, 0, new int[]{8, 2, 5}), 0f, 0f);
        assertTrue(greyish(px[H / 2 * W + W / 2]), "the block is under the crosshair");
        // turned round, it is behind the player and not drawn
        int[] behind = render(floor(0, 0, new int[]{8, 2, 5}), 180f, 0f);
        assertFalse(greyish(behind[H / 2 * W + W / 2]));
    }

    @Test
    void positiveYawTurnsLeft() {
        // a block to the player's left (-X); at yaw 90 it is straight ahead
        int[] px = render(floor(0, 0, new int[]{5, 2, 8}), 90f, 0f);
        assertTrue(greyish(px[H / 2 * W + W / 2]));
        // at yaw 45 it is on the left half of the picture
        int[] half = render(floor(0, 0, new int[]{5, 2, 8}), 45f, 0f);
        boolean leftSide = false, rightSide = false;
        for (int x = 0; x < W; x++) {
            if (greyish(half[H / 2 * W + x])) { if (x < W / 2) leftSide = true; else rightSide = true; }
        }
        assertTrue(leftSide && !rightSide, "a block to the left appears on the left");
    }

    @Test
    void projectsTheSpotTheEyeLooksAtToTheMiddle() {
        VoxelSoftwareRenderer renderer = new VoxelSoftwareRenderer();
        renderer.render(new int[W * H], W, H, new VoxelSoftwareRenderer.Camera(0, 10, 0, 0f, 0f, 75f), List.of(), List.of());
        float[] centre = renderer.project(0, 10, -5);
        assertEquals(W / 2f, centre[0], 0.01f);
        assertEquals(H / 2f, centre[1], 0.01f);
        assertNull(renderer.project(0, 10, 5), "points behind the eye have no place on screen");
        assertNotNull(renderer.projectSegment(0, 10, 5, 0, 10, -5), "a line that crosses in front is clipped, not dropped");
        assertNull(renderer.projectSegment(0, 10, 5, 1, 10, 6));
    }

    @Test
    void facesBetweenTwoLoadedChunksAreLeftOut() {
        VoxelChunkEngine engine = new VoxelChunkEngine();
        ChunkData chunk = floor(0, 0, null);
        int alone = engine.greedyMesh(chunk, Season.SPRING).quads().size();
        // every neighbour has the same floor: the four side strips are hidden
        int joined = engine.greedyMesh(chunk, Season.SPRING,
            (x, y, z) -> y == 0 ? VoxelChunkEngine.BLOCK_GRASS : VoxelChunkEngine.BLOCK_AIR).quads().size();
        assertEquals(6, alone, "a lone slab has six faces");
        assertEquals(2, joined, "with neighbours only its top and bottom show");
    }

    @Test
    void mobsAreDrawnAsBoxes() {
        VoxelSoftwareRenderer renderer = new VoxelSoftwareRenderer();
        int[] px = new int[W * H];
        renderer.render(px, W, H, new VoxelSoftwareRenderer.Camera(0, 1, 0, 0f, 0f, 75f), List.of(),
            List.of(new VoxelSoftwareRenderer.Box(-0.5, 0.5, -4, 0.5, 1.5, -3, 0xFF0000)));
        int centre = px[H / 2 * W + W / 2];
        assertTrue(((centre >> 16) & 255) > 100 && ((centre >> 8) & 255) < 60, "the red box is in the middle");
    }
}
