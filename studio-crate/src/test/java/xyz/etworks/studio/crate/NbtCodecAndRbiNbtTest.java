package xyz.etworks.studio.crate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class NbtCodecAndRbiNbtTest {
    @TempDir Path temp;

    @Test void readsAndWritesPlainAndGzipNbtWithoutLosingTypes() throws Exception {
        NbtCodec codec = new NbtCodec();
        NbtCodec.Tag source = NbtCodec.Tag.compound("root",
            new NbtCodec.Tag("health", NbtCodec.Type.FLOAT, 1.5f),
            new NbtCodec.Tag("name", NbtCodec.Type.STRING, "Rose smith"),
            new NbtCodec.Tag("position", NbtCodec.Type.INT_ARRAY, new int[]{1, 2, 3}),
            new NbtCodec.Tag("bytes", NbtCodec.Type.BYTE_ARRAY, new byte[]{1, 2, 3}),
            new NbtCodec.Tag("ticks", NbtCodec.Type.LIST, List.of(
                new NbtCodec.Tag("", NbtCodec.Type.LONG, 4L),
                new NbtCodec.Tag("", NbtCodec.Type.LONG, 5L))));
        for (var compression : NbtCodec.Compression.values()) {
            byte[] encoded = codec.write(source, compression);
            NbtCodec.Tag decoded = codec.read(new java.io.ByteArrayInputStream(encoded));
            assertEquals("root", decoded.name());
            assertEquals(1.5f, decoded.children().get(0).value());
            assertArrayEquals(new int[]{1, 2, 3}, (int[]) decoded.children().get(2).value());
            assertArrayEquals(new byte[]{1, 2, 3}, (byte[]) decoded.children().get(3).value());
        }
    }

    @Test void textRoundTripAndCratePackingPreserveTypedTreeIncludingStringAndCompoundLists() throws Exception {
        NbtCodec codec = new NbtCodec();
        RbiNbtFormat format = new RbiNbtFormat();
        NbtCodec.Tag root = NbtCodec.Tag.compound("",
            new NbtCodec.Tag("health", NbtCodec.Type.FLOAT, 1.5f),
            new NbtCodec.Tag("region", NbtCodec.Type.COMPOUND, List.of(new NbtCodec.Tag("x", NbtCodec.Type.INT, 42))),
            new NbtCodec.Tag("values", NbtCodec.Type.LIST, List.of(
                new NbtCodec.Tag("", NbtCodec.Type.LONG, 10L),
                new NbtCodec.Tag("", NbtCodec.Type.LONG, 11L))),
            new NbtCodec.Tag("biomes", NbtCodec.Type.LIST, List.of(
                new NbtCodec.Tag("", NbtCodec.Type.STRING, "rbi:marshintine"),
                new NbtCodec.Tag("", NbtCodec.Type.STRING, "rbi:rose_shrine"))),
            new NbtCodec.Tag("entities", NbtCodec.Type.LIST, List.of(
                NbtCodec.Tag.compound("", new NbtCodec.Tag("id", NbtCodec.Type.STRING, "rbi:anvil")))));
        String source = format.write("rbi:demo", root);
        var parsed = format.parse(source);
        assertEquals("rbi:demo", parsed.id());
        assertArrayEquals(codec.write(root, NbtCodec.Compression.NONE), codec.write(parsed.root(), NbtCodec.Compression.NONE));
        Files.createDirectories(temp.resolve("structures"));
        Files.writeString(temp.resolve("structures/demo.rbinbt"), source);
        Path crate = temp.resolve("demo.rbicrate");
        new CrateProjectManager().packCrate(temp, crate);
        Path unpacked = temp.resolve("unpacked");
        assertTrue(new CrateProjectManager().unpackCrate(crate, unpacked).valid());
        assertEquals(source, Files.readString(unpacked.resolve("structures/demo.rbinbt")));
    }
}
