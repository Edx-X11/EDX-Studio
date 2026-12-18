package xyz.etworks.studio.tools;

import xyz.etworks.studio.crate.CrateProjectManager;
import xyz.etworks.studio.crate.NbtCodec;
import xyz.etworks.studio.crate.RbiNbtFormat;
import xyz.etworks.studio.viewport.VoxelChunkEngine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Saves and loads voxel worlds to .rbicrate archives containing level.rbinbt and
 * RLE-compressed region/r.<rx>.<rz>.rbinbt files.
 */
public final class VoxelWorldSaveManager {
    public record WorldSave(
        String levelName,
        long seed,
        VoxelChunkEngine.Season season,
        int spawnX,
        int spawnY,
        int spawnZ,
        List<VoxelChunkEngine.ChunkData> chunks
    ) {
        public WorldSave {
            levelName = Objects.requireNonNullElse(levelName, "Marshintine");
            season = Objects.requireNonNullElse(season, VoxelChunkEngine.Season.SPRING);
            chunks = List.copyOf(chunks);
        }
    }

    private final RbiNbtFormat rbiNbt = new RbiNbtFormat();
    private final CrateProjectManager crateManager = new CrateProjectManager();

    public void save(WorldSave world, Path crateFile) throws IOException {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(crateFile, "crateFile");
        Path stage = Files.createTempDirectory("edx-voxel-world-");
        try {
            NbtCodec.Tag levelTag = NbtCodec.Tag.compound("",
                new NbtCodec.Tag("LevelName", NbtCodec.Type.STRING, world.levelName()),
                new NbtCodec.Tag("Seed", NbtCodec.Type.LONG, world.seed()),
                new NbtCodec.Tag("Season", NbtCodec.Type.STRING, world.season().name()),
                new NbtCodec.Tag("SpawnX", NbtCodec.Type.INT, world.spawnX()),
                new NbtCodec.Tag("SpawnY", NbtCodec.Type.INT, world.spawnY()),
                new NbtCodec.Tag("SpawnZ", NbtCodec.Type.INT, world.spawnZ()),
                new NbtCodec.Tag("FormatVersion", NbtCodec.Type.INT, 1)
            );
            Files.writeString(stage.resolve("level.rbinbt"), rbiNbt.write("rbi:level", levelTag));

            Map<String, List<VoxelChunkEngine.ChunkData>> regions = new TreeMap<>();
            for (var chunk : world.chunks()) {
                int rx = Math.floorDiv(chunk.chunkX(), 32);
                int rz = Math.floorDiv(chunk.chunkZ(), 32);
                regions.computeIfAbsent("r." + rx + "." + rz + ".rbinbt", k -> new ArrayList<>()).add(chunk);
            }
            Path regionDir = stage.resolve("region");
            Files.createDirectories(regionDir);
            for (var entry : regions.entrySet()) {
                List<NbtCodec.Tag> chunkTags = new ArrayList<>();
                for (var chunk : entry.getValue()) {
                    int[] rle = encodeRle(chunk.blocks());
                    chunkTags.add(NbtCodec.Tag.compound(
                        "c_" + chunk.chunkX() + "_" + chunk.chunkZ(),
                        new NbtCodec.Tag("cx", NbtCodec.Type.INT, chunk.chunkX()),
                        new NbtCodec.Tag("cz", NbtCodec.Type.INT, chunk.chunkZ()),
                        new NbtCodec.Tag("rle_blocks", NbtCodec.Type.INT_ARRAY, rle)
                    ));
                }
                NbtCodec.Tag regionRoot = NbtCodec.Tag.compound("", chunkTags.toArray(NbtCodec.Tag[]::new));
                Files.writeString(regionDir.resolve(entry.getKey()),
                    rbiNbt.write("rbi:region_" + entry.getKey().replace(".rbinbt", ""), regionRoot));
            }
            crateManager.packCrate(stage, crateFile);
        } finally {
            deleteQuietly(stage);
        }
    }

    public WorldSave load(Path crateFile) throws IOException {
        Objects.requireNonNull(crateFile, "crateFile");
        Path stage = Files.createTempDirectory("edx-voxel-load-");
        try {
            var verification = crateManager.unpackCrate(crateFile, stage);
            if (!verification.valid()) {
                throw new IOException("Invalid world crate: " + String.join(", ", verification.failures()));
            }
            Path levelPath = stage.resolve("level.rbinbt");
            if (!Files.isRegularFile(levelPath)) throw new IOException("World crate is missing level.rbinbt");
            var levelDoc = rbiNbt.parse(Files.readString(levelPath));
            Map<String, NbtCodec.Tag> level = byName(levelDoc.root().children());
            String name = (String) level.get("LevelName").value();
            long seed = ((Number) level.get("Seed").value()).longValue();
            VoxelChunkEngine.Season season = VoxelChunkEngine.Season.valueOf((String) level.get("Season").value());
            int sx = ((Number) level.get("SpawnX").value()).intValue();
            int sy = ((Number) level.get("SpawnY").value()).intValue();
            int sz = ((Number) level.get("SpawnZ").value()).intValue();

            List<VoxelChunkEngine.ChunkData> chunks = new ArrayList<>();
            Path regionDir = stage.resolve("region");
            if (Files.isDirectory(regionDir)) {
                try (var files = Files.list(regionDir)) {
                    for (Path regionFile : files.filter(p -> p.getFileName().toString().endsWith(".rbinbt")).sorted().toList()) {
                        var regionDoc = rbiNbt.parse(Files.readString(regionFile));
                        for (NbtCodec.Tag chunkTag : regionDoc.root().children()) {
                            Map<String, NbtCodec.Tag> fields = byName(chunkTag.children());
                            int cx = ((Number) fields.get("cx").value()).intValue();
                            int cz = ((Number) fields.get("cz").value()).intValue();
                            int[] rle = (int[]) fields.get("rle_blocks").value();
                            chunks.add(new VoxelChunkEngine.ChunkData(cx, cz, decodeRle(rle)));
                        }
                    }
                }
            }
            return new WorldSave(name, seed, season, sx, sy, sz, chunks);
        } finally {
            deleteQuietly(stage);
        }
    }

    static int[] encodeRle(int[] blocks) {
        if (blocks.length == 0) return new int[0];
        List<Integer> out = new ArrayList<>();
        int current = blocks[0], count = 1;
        for (int i = 1; i < blocks.length; i++) {
            if (blocks[i] == current) {
                count++;
            } else {
                out.add(count);
                out.add(current);
                current = blocks[i];
                count = 1;
            }
        }
        out.add(count);
        out.add(current);
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    static int[] decodeRle(int[] rle) throws IOException {
        if ((rle.length & 1) != 0) throw new IOException("Corrupt RLE stream length");
        int[] blocks = new int[VoxelChunkEngine.VOLUME];
        int cursor = 0;
        for (int i = 0; i < rle.length; i += 2) {
            int count = rle[i];
            int blockId = rle[i + 1];
            if (count <= 0 || cursor + count > blocks.length) throw new IOException("Invalid RLE run count");
            Arrays.fill(blocks, cursor, cursor + count, blockId);
            cursor += count;
        }
        if (cursor != blocks.length) throw new IOException("RLE chunk stream did not fill chunk volume");
        return blocks;
    }

    private static Map<String, NbtCodec.Tag> byName(List<NbtCodec.Tag> tags) {
        Map<String, NbtCodec.Tag> map = new HashMap<>();
        for (var tag : tags) map.put(tag.name(), tag);
        return map;
    }

    private static void deleteQuietly(Path dir) {
        try (var s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }
}
