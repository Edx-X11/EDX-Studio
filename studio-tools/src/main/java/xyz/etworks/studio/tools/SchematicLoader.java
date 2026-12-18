package xyz.etworks.studio.tools;

import xyz.etworks.studio.crate.NbtCodec;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Sponge v2/v3 and classic MCEdit schematic interchange, using the project's NBT codec. */
public final class SchematicLoader {
    public record VoxelWorld(int width, int height, int length, List<String> palette, int[] blocks) {
        public VoxelWorld {
            if (width < 1 || height < 1 || length < 1) throw new IllegalArgumentException("Dimensions must be positive");
            palette = List.copyOf(palette);
            blocks = blocks.clone();
            if (blocks.length != Math.multiplyExact(Math.multiplyExact(width, height), length)) {
                throw new IllegalArgumentException("Block buffer does not match dimensions");
            }
        }
        @Override public int[] blocks() { return blocks.clone(); }
        public int index(int x, int y, int z) { return (y * length + z) * width + x; }
    }

    private final NbtCodec codec = new NbtCodec();

    public VoxelWorld read(Path file) throws IOException { return read(codec.read(file)); }

    public VoxelWorld read(NbtCodec.Tag root) throws IOException {
        Map<String, NbtCodec.Tag> top = children(root);
        if (top.containsKey("Schematic") && top.get("Schematic").type() == NbtCodec.Type.COMPOUND) {
            top = children(top.get("Schematic"));
        }
        NbtCodec.Tag blocks = top.get("Blocks");
        if (blocks != null && blocks.type() == NbtCodec.Type.COMPOUND) return sponge(top, children(blocks));
        if (top.containsKey("Palette") || top.containsKey("BlockData")) return sponge(top, top);
        return classic(top);
    }

    private VoxelWorld sponge(Map<String, NbtCodec.Tag> root, Map<String, NbtCodec.Tag> blockData) throws IOException {
        int w = integer(root, "Width"), h = integer(root, "Height"), l = integer(root, "Length");
        NbtCodec.Tag paletteTag = blockData.get("Palette");
        if (paletteTag == null) paletteTag = root.get("Palette");
        Map<Integer, String> ids = new TreeMap<>();
        for (var e : children(paletteTag).entrySet()) {
            ids.put(((Number) e.getValue().value()).intValue(), e.getKey());
        }
        if (ids.isEmpty()) throw new IOException("Sponge schematic has no block palette");
        int max = ids.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<String> palette = new ArrayList<>(Collections.nCopies(max + 1, "minecraft:air"));
        ids.forEach(palette::set);

        NbtCodec.Tag data = blockData.get("Data");
        if (data == null) data = root.get("BlockData");
        if (data == null || data.type() != NbtCodec.Type.BYTE_ARRAY) {
            throw new IOException("Sponge schematic is missing packed BlockData");
        }
        byte[] bytes = (byte[]) data.value();
        int[] blocks = new int[Math.multiplyExact(Math.multiplyExact(w, h), l)];
        int cursor = 0;
        for (int i = 0; i < blocks.length; i++) {
            int value = 0, shift = 0;
            while (true) {
                if (cursor >= bytes.length || shift > 28) throw new IOException("Truncated/invalid Sponge varint block data");
                int b = bytes[cursor++] & 255;
                value |= (b & 127) << shift;
                if ((b & 128) == 0) break;
                shift += 7;
            }
            if (value >= palette.size()) throw new IOException("Palette index outside palette: " + value);
            blocks[i] = value;
        }
        return new VoxelWorld(w, h, l, palette, blocks);
    }

    private VoxelWorld classic(Map<String, NbtCodec.Tag> root) throws IOException {
        int w = integer(root, "Width"), h = integer(root, "Height"), l = integer(root, "Length");
        NbtCodec.Tag blocksTag = root.get("Blocks");
        if (blocksTag == null || blocksTag.type() != NbtCodec.Type.BYTE_ARRAY) {
            throw new IOException("Classic schematic is missing Blocks byte array");
        }
        byte[] raw = (byte[]) blocksTag.value();
        int size = Math.multiplyExact(Math.multiplyExact(w, h), l);
        if (raw.length != size) throw new IOException("Classic schematic Blocks length mismatch");
        byte[] add = root.containsKey("AddBlocks") ? (byte[]) root.get("AddBlocks").value() : new byte[0];
        LinkedHashMap<Integer, String> palette = new LinkedHashMap<>();
        int[] values = new int[size];
        for (int i = 0; i < size; i++) {
            int id = raw[i] & 255;
            if (add.length > (i >> 1)) {
                int half = add[i >> 1] & 255;
                id |= ((i & 1) == 0 ? half & 15 : half >> 4) << 8;
            }
            palette.putIfAbsent(id, "legacy:block_" + id);
            values[i] = id;
        }
        List<String> names = new ArrayList<>();
        Map<Integer, Integer> remap = new HashMap<>();
        for (var e : palette.keySet()) {
            remap.put(e, names.size());
            names.add(palette.get(e));
        }
        for (int i = 0; i < size; i++) values[i] = remap.get(values[i]);
        return new VoxelWorld(w, h, l, names, values);
    }

    public void writeSpongeV2(Path target, VoxelWorld world) throws IOException {
        NbtCodec.Tag root = NbtCodec.Tag.compound("Schematic",
            new NbtCodec.Tag("Version", NbtCodec.Type.INT, 2),
            new NbtCodec.Tag("DataVersion", NbtCodec.Type.INT, 3700),
            new NbtCodec.Tag("Width", NbtCodec.Type.SHORT, (short) world.width()),
            new NbtCodec.Tag("Height", NbtCodec.Type.SHORT, (short) world.height()),
            new NbtCodec.Tag("Length", NbtCodec.Type.SHORT, (short) world.length()),
            NbtCodec.Tag.compound("Metadata"),
            NbtCodec.Tag.compound("Palette", paletteTags(world)),
            new NbtCodec.Tag("BlockData", NbtCodec.Type.BYTE_ARRAY, encodeVarints(world.blocks()))
        );
        writeGzip(target, root);
    }

    public void writeSpongeV3(Path target, VoxelWorld world) throws IOException {
        NbtCodec.Tag blocksCompound = NbtCodec.Tag.compound("Blocks",
            NbtCodec.Tag.compound("Palette", paletteTags(world)),
            new NbtCodec.Tag("Data", NbtCodec.Type.BYTE_ARRAY, encodeVarints(world.blocks()))
        );
        NbtCodec.Tag schematic = NbtCodec.Tag.compound("Schematic",
            new NbtCodec.Tag("Version", NbtCodec.Type.INT, 3),
            new NbtCodec.Tag("DataVersion", NbtCodec.Type.INT, 3953),
            new NbtCodec.Tag("Width", NbtCodec.Type.SHORT, (short) world.width()),
            new NbtCodec.Tag("Height", NbtCodec.Type.SHORT, (short) world.height()),
            new NbtCodec.Tag("Length", NbtCodec.Type.SHORT, (short) world.length()),
            NbtCodec.Tag.compound("Metadata"),
            blocksCompound
        );
        writeGzip(target, schematic);
    }

    public void writeClassic(Path target, VoxelWorld world) throws IOException {
        int[] blocks = world.blocks();
        byte[] low = new byte[blocks.length];
        byte[] data = new byte[blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            low[i] = (byte) (blocks[i] & 0xFF);
        }
        NbtCodec.Tag root = NbtCodec.Tag.compound("Schematic",
            new NbtCodec.Tag("Materials", NbtCodec.Type.STRING, "Alpha"),
            new NbtCodec.Tag("Width", NbtCodec.Type.SHORT, (short) world.width()),
            new NbtCodec.Tag("Height", NbtCodec.Type.SHORT, (short) world.height()),
            new NbtCodec.Tag("Length", NbtCodec.Type.SHORT, (short) world.length()),
            new NbtCodec.Tag("Blocks", NbtCodec.Type.BYTE_ARRAY, low),
            new NbtCodec.Tag("Data", NbtCodec.Type.BYTE_ARRAY, data)
        );
        writeGzip(target, root);
    }

    private void writeGzip(Path target, NbtCodec.Tag root) throws IOException {
        Files.createDirectories(target.toAbsolutePath().getParent());
        try (OutputStream out = Files.newOutputStream(target)) {
            codec.write(out, root, NbtCodec.Compression.GZIP);
        }
    }

    private static NbtCodec.Tag[] paletteTags(VoxelWorld world) {
        Map<String, Integer> palette = new LinkedHashMap<>();
        for (int i = 0; i < world.palette().size(); i++) palette.put(world.palette().get(i), i);
        List<NbtCodec.Tag> tags = new ArrayList<>();
        for (var e : palette.entrySet()) tags.add(new NbtCodec.Tag(e.getKey(), NbtCodec.Type.INT, e.getValue()));
        return tags.toArray(NbtCodec.Tag[]::new);
    }

    private static byte[] encodeVarints(int[] blocks) {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        for (int id : blocks) {
            int v = id;
            while ((v & ~127) != 0) {
                packed.write((v & 127) | 128);
                v >>>= 7;
            }
            packed.write(v);
        }
        return packed.toByteArray();
    }

    private static Map<String, NbtCodec.Tag> children(NbtCodec.Tag tag) throws IOException {
        if (tag == null || tag.type() != NbtCodec.Type.COMPOUND) {
            throw new IOException("Schematic root/section must be a compound");
        }
        Map<String, NbtCodec.Tag> m = new HashMap<>();
        for (var child : tag.children()) m.put(child.name(), child);
        return m;
    }

    private static int integer(Map<String, NbtCodec.Tag> tags, String key) throws IOException {
        NbtCodec.Tag tag = tags.get(key);
        if (tag == null || !(tag.value() instanceof Number n)) {
            throw new IOException("Missing numeric schematic dimension " + key);
        }
        int v = n.intValue();
        if (v < 1 || v > 32767) throw new IOException("Schematic dimension out of bounds: " + key);
        return v;
    }
}
