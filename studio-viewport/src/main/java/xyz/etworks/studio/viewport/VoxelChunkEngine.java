package xyz.etworks.studio.viewport;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Clean-room 16x128x16 voxel chunk generator (3D octave Perlin Alpha/Infdev terrain),
 * 6-axis greedy mesher, Marshintine 4-season tinting, and glowing Rose Crystals.
 */
public final class VoxelChunkEngine {
    public static final int CHUNK_WIDTH = 16;
    public static final int CHUNK_HEIGHT = 128;
    public static final int CHUNK_DEPTH = 16;
    public static final int VOLUME = CHUNK_WIDTH * CHUNK_HEIGHT * CHUNK_DEPTH;

    public static final int BLOCK_AIR = 0;
    public static final int BLOCK_BEDROCK = 1;
    public static final int BLOCK_STONE = 2;
    public static final int BLOCK_DIRT = 3;
    public static final int BLOCK_GRASS = 4;
    public static final int BLOCK_WATER = 5;
    public static final int BLOCK_ROSE_CRYSTAL = 6;
    public static final int BLOCK_TIMBER_LOG = 7;
    public static final int BLOCK_COBBLE = 8;
    public static final int BLOCK_GLASS_LANTERN = 9;
    public static final int BLOCK_TORCH = 10;

    /** Marshintine-friendly aliases used by the first-person sandbox controller. */
    public static final int BLOCK_SLATE_STONE = BLOCK_STONE;
    public static final int BLOCK_ROSE_GRASS = BLOCK_GRASS;
    public static final int BLOCK_LOCH_WATER = BLOCK_WATER;

    public enum Season {
        SPRING(new float[]{0.48f, 0.84f, 0.52f}),
        SUMMER(new float[]{0.38f, 0.75f, 0.42f}),
        AUTUMN(new float[]{0.86f, 0.58f, 0.34f}),
        WINTER(new float[]{0.82f, 0.90f, 0.96f});

        private final float[] tint;
        Season(float[] tint) { this.tint = tint; }
        public float[] tintRgb() { return tint.clone(); }
    }

    public enum FaceAxis {
        POS_X(1, 0, 0), NEG_X(-1, 0, 0),
        POS_Y(0, 1, 0), NEG_Y(0, -1, 0),
        POS_Z(0, 0, 1), NEG_Z(0, 0, -1);

        public final int nx, ny, nz;
        FaceAxis(int nx, int ny, int nz) { this.nx = nx; this.ny = ny; this.nz = nz; }
    }

    public record ChunkData(int chunkX, int chunkZ, int[] blocks) {
        public ChunkData {
            blocks = blocks.clone();
            if (blocks.length != VOLUME) throw new IllegalArgumentException("Chunk must have " + VOLUME + " blocks");
        }

        @Override public int[] blocks() { return blocks.clone(); }

        public int blockAt(int x, int y, int z) {
            if (x < 0 || x >= CHUNK_WIDTH || y < 0 || y >= CHUNK_HEIGHT || z < 0 || z >= CHUNK_DEPTH) return BLOCK_AIR;
            return blocks[(y * CHUNK_DEPTH + z) * CHUNK_WIDTH + x];
        }

        public static int index(int x, int y, int z) {
            return (y * CHUNK_DEPTH + z) * CHUNK_WIDTH + x;
        }
    }

    /**
     * Mutable chunk handle used by live gameplay systems. Edits flip a dirty flag so callers
     * can rebuild the greedy mesh immediately without re-generating terrain.
     */
    public static final class VoxelChunk {
        private final ChunkData data;
        private boolean dirty;

        public VoxelChunk(ChunkData data) {
            this.data = Objects.requireNonNull(data, "data");
        }

        public int chunkX() { return data.chunkX(); }
        public int chunkZ() { return data.chunkZ(); }
        public ChunkData data() { return data; }
        public boolean isDirty() { return dirty; }
        public void markClean() { dirty = false; }

        public int getBlock(int x, int y, int z) {
            return data.blockAt(x, y, z);
        }

        public void setBlock(int x, int y, int z, int blockId) {
            if (x < 0 || x >= CHUNK_WIDTH || y < 0 || y >= CHUNK_HEIGHT || z < 0 || z >= CHUNK_DEPTH) return;
            int index = ChunkData.index(x, y, z);
            if (data.blocks[index] == blockId) return;
            data.blocks[index] = blockId;
            dirty = true;
        }

        public ChunkMesh greedyMesh(Season season) {
            ChunkMesh mesh = new VoxelChunkEngine().greedyMesh(data, season);
            dirty = false;
            return mesh;
        }
    }

    public record GreedyQuad(
        int x, int y, int z,
        int width, int height,
        FaceAxis axis,
        int blockId,
        float[] colorRgb,
        boolean emissive
    ) {
        public GreedyQuad {
            colorRgb = colorRgb.clone();
        }
        @Override public float[] colorRgb() { return colorRgb.clone(); }
    }

    public record ChunkMesh(int chunkX, int chunkZ, List<GreedyQuad> quads, int roseCrystalCount) {
        public ChunkMesh { quads = List.copyOf(quads); }
    }

    /** Generates a deterministic 16x128x16 chunk using 3D octave Perlin noise + overhangs + Rose Crystals. */
    public ChunkData generateChunk(long seed, int chunkX, int chunkZ) {
        int[] blocks = new int[VOLUME];
        Perlin3D perlin = new Perlin3D(seed);
        int baseX = chunkX * CHUNK_WIDTH;
        int baseZ = chunkZ * CHUNK_DEPTH;

        for (int z = 0; z < CHUNK_DEPTH; z++) {
            for (int x = 0; x < CHUNK_WIDTH; x++) {
                int wx = baseX + x;
                int wz = baseZ + z;
                double continent = perlin.fbm(wx / 64.0, 0.0, wz / 64.0, 4);
                double hill = perlin.fbm(wx / 28.0, 3.1, wz / 28.0, 3);
                int surfaceHint = (int) Math.round(62 + continent * 22 + hill * 14);

                for (int y = 0; y < CHUNK_HEIGHT; y++) {
                    int idx = ChunkData.index(x, y, z);
                    if (y == 0) {
                        blocks[idx] = BLOCK_BEDROCK;
                        continue;
                    }
                    double density3d = perlin.fbm(wx / 22.0, y / 18.0, wz / 22.0, 3);
                    double falloff = (surfaceHint - y) / 14.0;
                    double density = falloff + density3d * 0.75;
                    if (density > 0.0) {
                        blocks[idx] = BLOCK_STONE;
                    } else if (y <= 58) {
                        blocks[idx] = BLOCK_WATER;
                    }
                }

                // Top soil pass + glowing Marshintine Rose Crystals
                int topY = -1;
                for (int y = CHUNK_HEIGHT - 2; y >= 1; y--) {
                    int idx = ChunkData.index(x, y, z);
                    int above = blocks[ChunkData.index(x, y + 1, z)];
                    if (blocks[idx] == BLOCK_STONE && (above == BLOCK_AIR || above == BLOCK_WATER)) {
                        if (above == BLOCK_AIR && y >= 58) {
                            blocks[idx] = BLOCK_GRASS;
                            for (int d = 1; d <= 3 && y - d >= 1; d++) {
                                int under = ChunkData.index(x, y - d, z);
                                if (blocks[under] == BLOCK_STONE) blocks[under] = BLOCK_DIRT;
                            }
                            if (topY < 0) topY = y;
                        } else {
                            blocks[idx] = BLOCK_DIRT;
                        }
                    }
                }
                if (topY >= 60 && topY < CHUNK_HEIGHT - 3 && crystalNoise(seed, wx, wz)) {
                    blocks[ChunkData.index(x, topY + 1, z)] = BLOCK_ROSE_CRYSTAL;
                    if (perlin.fbm(wx / 7.0, 9.0, wz / 7.0, 2) > 0.1) {
                        blocks[ChunkData.index(x, topY + 2, z)] = BLOCK_ROSE_CRYSTAL;
                    }
                }
            }
        }
        return new ChunkData(chunkX, chunkZ, blocks);
    }

    /** The block at a world position outside the chunk being meshed (its neighbours). */
    @FunctionalInterface
    public interface WorldBlocks {
        int blockAt(int worldX, int y, int worldZ);
    }

    /** Performs 6-axis greedy meshing over exposed faces with Marshintine 4-season tinting. */
    public ChunkMesh greedyMesh(ChunkData chunk, Season season) {
        return greedyMesh(chunk, season, null);
    }

    /**
     * Greedy meshing that looks into the neighbouring chunks, so faces between two loaded chunks
     * that touch solid blocks are left out. With no {@code world}, everything outside the chunk
     * counts as air.
     */
    public ChunkMesh greedyMesh(ChunkData chunk, Season season, WorldBlocks world) {
        Objects.requireNonNull(chunk, "chunk");
        Objects.requireNonNull(season, "season");
        List<GreedyQuad> quads = new ArrayList<>();
        int crystals = 0;
        for (int b : chunk.blocks) if (b == BLOCK_ROSE_CRYSTAL) crystals++;

        int[] dims = {CHUNK_WIDTH, CHUNK_HEIGHT, CHUNK_DEPTH};
        for (int d = 0; d < 3; d++) {
            int u = (d + 1) % 3;
            int v = (d + 2) % 3;
            int[] x = new int[3];
            int[] q = new int[3];
            q[d] = 1;
            int[] mask = new int[dims[u] * dims[v]];

            for (int dir : new int[]{1, -1}) {
                FaceAxis axis = axisFor(d, dir);
                for (x[d] = 0; x[d] < dims[d]; x[d]++) {
                    Arrays.fill(mask, 0);
                    int n = 0;
                    for (x[v] = 0; x[v] < dims[v]; x[v]++) {
                        for (x[u] = 0; x[u] < dims[u]; x[u]++) {
                            int current = chunk.blockAt(x[0], x[1], x[2]);
                            int nx = x[0] + dir * q[0], ny = x[1] + dir * q[1], nz = x[2] + dir * q[2];
                            int neighbor = world != null && ny >= 0 && ny < CHUNK_HEIGHT
                                    && (nx < 0 || nx >= CHUNK_WIDTH || nz < 0 || nz >= CHUNK_DEPTH)
                                ? world.blockAt(chunk.chunkX() * CHUNK_WIDTH + nx, ny, chunk.chunkZ() * CHUNK_DEPTH + nz)
                                : chunk.blockAt(nx, ny, nz);
                            boolean visible = current != BLOCK_AIR && (neighbor == BLOCK_AIR || (neighbor == BLOCK_WATER && current != BLOCK_WATER));
                            mask[n++] = visible ? current : 0;
                        }
                    }

                    n = 0;
                    for (int j = 0; j < dims[v]; j++) {
                        for (int i = 0; i < dims[u]; ) {
                            int blockId = mask[n];
                            if (blockId != 0) {
                                int w = 1;
                                while (i + w < dims[u] && mask[n + w] == blockId) w++;
                                int h = 1;
                                outer:
                                while (j + h < dims[v]) {
                                    for (int k = 0; k < w; k++) {
                                        if (mask[n + k + h * dims[u]] != blockId) break outer;
                                    }
                                    h++;
                                }
                                int[] pos = new int[3];
                                pos[d] = x[d];
                                pos[u] = i;
                                pos[v] = j;
                                quads.add(new GreedyQuad(
                                    pos[0], pos[1], pos[2], w, h, axis, blockId,
                                    colorFor(blockId, season), blockId == BLOCK_ROSE_CRYSTAL
                                ));
                                for (int l = 0; l < h; l++) {
                                    for (int k = 0; k < w; k++) mask[n + k + l * dims[u]] = 0;
                                }
                                i += w;
                                n += w;
                            } else {
                                i++;
                                n++;
                            }
                        }
                    }
                }
            }
        }
        return new ChunkMesh(chunk.chunkX(), chunk.chunkZ(), quads, crystals);
    }

    private static FaceAxis axisFor(int d, int dir) {
        return switch (d) {
            case 0 -> dir > 0 ? FaceAxis.POS_X : FaceAxis.NEG_X;
            case 1 -> dir > 0 ? FaceAxis.POS_Y : FaceAxis.NEG_Y;
            default -> dir > 0 ? FaceAxis.POS_Z : FaceAxis.NEG_Z;
        };
    }

    /** The colour a block is drawn in, as 0xRRGGBB (grass follows the season). */
    public static int blockColorRgb(int blockId, Season season) {
        float[] c = colorFor(blockId, season == null ? Season.SPRING : season);
        return (Math.round(c[0] * 255) << 16) | (Math.round(c[1] * 255) << 8) | Math.round(c[2] * 255);
    }

    private static float[] colorFor(int blockId, Season season) {
        return switch (blockId) {
            case BLOCK_BEDROCK -> new float[]{0.14f, 0.12f, 0.16f};
            case BLOCK_STONE -> new float[]{0.46f, 0.45f, 0.50f};
            case BLOCK_DIRT -> new float[]{0.47f, 0.33f, 0.24f};
            case BLOCK_GRASS -> season.tintRgb();
            case BLOCK_WATER -> new float[]{0.25f, 0.55f, 0.88f};
            case BLOCK_ROSE_CRYSTAL -> new float[]{0.96f, 0.45f, 0.71f};
            case BLOCK_TIMBER_LOG -> new float[]{0.57f, 0.36f, 0.20f};
            case BLOCK_COBBLE -> new float[]{0.42f, 0.43f, 0.47f};
            case BLOCK_GLASS_LANTERN -> new float[]{0.91f, 0.47f, 0.98f};
            case BLOCK_TORCH -> new float[]{0.98f, 0.75f, 0.14f};
            default -> new float[]{1f, 1f, 1f};
        };
    }

    private static boolean crystalNoise(long seed, int x, int z) {
        long h = seed ^ ((long) x * 0x632BE59BD9B4E019L) ^ ((long) z * 0x9E3779B185EBCA87L);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= (h >>> 31);
        return (h & 0x3F) == 0;
    }

    private static final class Perlin3D {
        private final int[] perm = new int[512];

        Perlin3D(long seed) {
            int[] p = new int[256];
            for (int i = 0; i < 256; i++) p[i] = i;
            java.util.Random rng = new java.util.Random(seed);
            for (int i = 255; i > 0; i--) {
                int j = rng.nextInt(i + 1);
                int tmp = p[i];
                p[i] = p[j];
                p[j] = tmp;
            }
            for (int i = 0; i < 512; i++) perm[i] = p[i & 255];
        }

        double fbm(double x, double y, double z, int octaves) {
            double total = 0, amp = 0.5, norm = 0;
            for (int o = 0; o < octaves; o++) {
                total += noise(x, y, z) * amp;
                norm += amp;
                amp *= 0.5;
                x *= 2.02;
                y *= 2.02;
                z *= 2.02;
            }
            return total / norm;
        }

        double noise(double x, double y, double z) {
            int X = (int) Math.floor(x) & 255;
            int Y = (int) Math.floor(y) & 255;
            int Z = (int) Math.floor(z) & 255;
            x -= Math.floor(x);
            y -= Math.floor(y);
            z -= Math.floor(z);
            double u = fade(x), v = fade(y), w = fade(z);
            int A = perm[X] + Y, AA = perm[A] + Z, AB = perm[A + 1] + Z;
            int B = perm[X + 1] + Y, BA = perm[B] + Z, BB = perm[B + 1] + Z;
            return lerp(w,
                lerp(v, lerp(u, grad(perm[AA], x, y, z), grad(perm[BA], x - 1, y, z)),
                    lerp(u, grad(perm[AB], x, y - 1, z), grad(perm[BB], x - 1, y - 1, z))),
                lerp(v, lerp(u, grad(perm[AA + 1], x, y, z - 1), grad(perm[BA + 1], x - 1, y, z - 1)),
                    lerp(u, grad(perm[AB + 1], x, y - 1, z - 1), grad(perm[BB + 1], x - 1, y - 1, z - 1))));
        }

        private static double fade(double t) { return t * t * t * (t * (t * 6 - 15) + 10); }
        private static double lerp(double t, double a, double b) { return a + t * (b - a); }
        private static double grad(int hash, double x, double y, double z) {
            int h = hash & 15;
            double u = h < 8 ? x : y;
            double v = h < 4 ? y : (h == 12 || h == 14 ? x : z);
            return ((h & 1) == 0 ? u : -u) + ((h & 2) == 0 ? v : -v);
        }
    }
}
