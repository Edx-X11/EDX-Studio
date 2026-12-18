package xyz.etworks.studio.viewport;

import xyz.etworks.studio.viewport.VoxelChunkEngine.VoxelChunk;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Objects;
import java.util.Queue;

/**
 * Deterministic CPU flood-fill lighting for Marshintine chunks. Computes sky light columns and
 * block light from emissive blocks without any GPU, LWJGL context, or external dependency.
 */
public final class VoxelLightPropagator {

    public static final int MAX_LIGHT = 15;

    private static final int[] DX = { 1, -1, 0, 0, 0, 0 };
    private static final int[] DY = { 0, 0, 1, -1, 0, 0 };
    private static final int[] DZ = { 0, 0, 0, 0, 1, -1 };

    public static final class ChunkLightMap {
        private final byte[] skyLight = new byte[VoxelChunkEngine.VOLUME];
        private final byte[] blockLight = new byte[VoxelChunkEngine.VOLUME];

        public int getSkyLight(int x, int y, int z) {
            if (!inBounds(x, y, z)) return MAX_LIGHT;
            return skyLight[index(x, y, z)] & 0xFF;
        }

        public int getBlockLight(int x, int y, int z) {
            if (!inBounds(x, y, z)) return 0;
            return blockLight[index(x, y, z)] & 0xFF;
        }

        void setSkyLight(int x, int y, int z, int level) {
            skyLight[index(x, y, z)] = (byte) Math.clamp(level, 0, MAX_LIGHT);
        }

        void setBlockLight(int x, int y, int z, int level) {
            blockLight[index(x, y, z)] = (byte) Math.clamp(level, 0, MAX_LIGHT);
        }

        /** Effective brightness in 0.05..1.0, with a cave ambient floor. */
        public float getCombinedBrightness(int x, int y, int z, float skyBrightness) {
            float sky = (getSkyLight(x, y, z) / (float) MAX_LIGHT) * skyBrightness;
            float block = getBlockLight(x, y, z) / (float) MAX_LIGHT;
            float combined = Math.max(sky, block);
            return 0.05f + 0.95f * (combined * combined * 0.6f + combined * 0.4f);
        }

        /** Applies warm E_DX Rose tint where local block light dominates. */
        public int shadeBlockColor(int baseArgb, int x, int y, int z, float skyBrightness) {
            float sky = (getSkyLight(x, y, z) / (float) MAX_LIGHT) * skyBrightness;
            float block = getBlockLight(x, y, z) / (float) MAX_LIGHT;
            float brightness = getCombinedBrightness(x, y, z, skyBrightness);

            int a = (baseArgb >>> 24) & 0xFF;
            int r = (baseArgb >>> 16) & 0xFF;
            int g = (baseArgb >>> 8) & 0xFF;
            int b = baseArgb & 0xFF;

            float warmFactor = Math.max(0.0f, block - sky) * 0.35f;
            float coolNightFactor = Math.max(0.0f, (1.0f - skyBrightness) * sky) * 0.25f;

            int shadedR = Math.clamp(Math.round(r * brightness * (1.0f + warmFactor - coolNightFactor * 0.3f)), 0, 255);
            int shadedG = Math.clamp(Math.round(g * brightness * (1.0f + warmFactor * 0.15f - coolNightFactor * 0.1f)), 0, 255);
            int shadedB = Math.clamp(Math.round(b * brightness * (1.0f + warmFactor * 0.45f + coolNightFactor * 0.4f)), 0, 255);

            return (a << 24) | (shadedR << 16) | (shadedG << 8) | shadedB;
        }

        private static boolean inBounds(int x, int y, int z) {
            return x >= 0 && x < VoxelChunkEngine.CHUNK_WIDTH
                    && y >= 0 && y < VoxelChunkEngine.CHUNK_HEIGHT
                    && z >= 0 && z < VoxelChunkEngine.CHUNK_DEPTH;
        }

        private static int index(int x, int y, int z) {
            return (y * VoxelChunkEngine.CHUNK_DEPTH + z) * VoxelChunkEngine.CHUNK_WIDTH + x;
        }
    }

    /** Recomputes sky shafts and emissive block flood fill for one chunk. */
    public ChunkLightMap computeChunkLighting(VoxelChunk chunk) {
        Objects.requireNonNull(chunk, "chunk");
        ChunkLightMap map = new ChunkLightMap();
        Arrays.fill(map.skyLight, (byte) 0);
        Arrays.fill(map.blockLight, (byte) 0);

        Queue<Integer> skyQueue = new ArrayDeque<>();
        Queue<Integer> blockQueue = new ArrayDeque<>();

        for (int z = 0; z < VoxelChunkEngine.CHUNK_DEPTH; z++) {
            for (int x = 0; x < VoxelChunkEngine.CHUNK_WIDTH; x++) {
                int currentSky = MAX_LIGHT;
                for (int y = VoxelChunkEngine.CHUNK_HEIGHT - 1; y >= 0; y--) {
                    int id = chunk.getBlock(x, y, z);
                    currentSky = Math.max(0, currentSky - getLightOpacity(id));
                    if (currentSky > 0) {
                        map.setSkyLight(x, y, z, currentSky);
                        skyQueue.add(packPos(x, y, z));
                    }
                    int emission = getBlockEmission(id);
                    if (emission > 0) {
                        map.setBlockLight(x, y, z, emission);
                        blockQueue.add(packPos(x, y, z));
                    }
                }
            }
        }

        while (!skyQueue.isEmpty()) {
            int packed = skyQueue.poll();
            int x = unpackX(packed);
            int y = unpackY(packed);
            int z = unpackZ(packed);
            int level = map.getSkyLight(x, y, z);
            if (level <= 1) continue;
            for (int dir = 0; dir < 6; dir++) {
                int nx = x + DX[dir], ny = y + DY[dir], nz = z + DZ[dir];
                if (!ChunkLightMap.inBounds(nx, ny, nz)) continue;
                int next = level - Math.max(1, getLightOpacity(chunk.getBlock(nx, ny, nz)));
                if (next > map.getSkyLight(nx, ny, nz)) {
                    map.setSkyLight(nx, ny, nz, next);
                    skyQueue.add(packPos(nx, ny, nz));
                }
            }
        }

        while (!blockQueue.isEmpty()) {
            int packed = blockQueue.poll();
            int x = unpackX(packed);
            int y = unpackY(packed);
            int z = unpackZ(packed);
            int level = map.getBlockLight(x, y, z);
            if (level <= 1) continue;
            for (int dir = 0; dir < 6; dir++) {
                int nx = x + DX[dir], ny = y + DY[dir], nz = z + DZ[dir];
                if (!ChunkLightMap.inBounds(nx, ny, nz)) continue;
                int next = level - Math.max(1, getLightOpacity(chunk.getBlock(nx, ny, nz)));
                if (next > map.getBlockLight(nx, ny, nz)) {
                    map.setBlockLight(nx, ny, nz, next);
                    blockQueue.add(packPos(nx, ny, nz));
                }
            }
        }
        return map;
    }

    public static int getBlockEmission(int blockId) {
        return switch (blockId) {
            case VoxelChunkEngine.BLOCK_ROSE_CRYSTAL -> 14;
            case VoxelChunkEngine.BLOCK_TORCH -> MAX_LIGHT;
            case VoxelChunkEngine.BLOCK_GLASS_LANTERN -> 12;
            default -> 0;
        };
    }

    public static int getLightOpacity(int blockId) {
        return switch (blockId) {
            case VoxelChunkEngine.BLOCK_AIR -> 0;
            case VoxelChunkEngine.BLOCK_ROSE_CRYSTAL,
                 VoxelChunkEngine.BLOCK_GLASS_LANTERN,
                 VoxelChunkEngine.BLOCK_TORCH -> 1;
            case VoxelChunkEngine.BLOCK_WATER -> 2;
            default -> MAX_LIGHT;
        };
    }

    private static int packPos(int x, int y, int z) {
        return (y << 8) | (z << 4) | x;
    }

    private static int unpackX(int packed) { return packed & 0xF; }
    private static int unpackY(int packed) { return (packed >>> 8) & 0xFF; }
    private static int unpackZ(int packed) { return (packed >>> 4) & 0xF; }
}
