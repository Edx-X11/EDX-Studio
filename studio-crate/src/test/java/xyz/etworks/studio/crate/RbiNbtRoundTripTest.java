package xyz.etworks.studio.crate;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RbiNbtRoundTripTest {
    private final NbtCodec codec = new NbtCodec();
    private final RbiNbtFormat format = new RbiNbtFormat();

    private void assertRoundTrip(NbtCodec.Tag root) throws Exception {
        String text = format.write("rbi:test", root);
        NbtCodec.Tag parsed = format.parse(text).root();
        assertArrayEquals(codec.write(root, NbtCodec.Compression.NONE), codec.write(parsed, NbtCodec.Compression.NONE), text);
        assertEquals(text, format.write("rbi:test", parsed), "writing twice is stable");
    }

    @Test void edgeCaseValuesSurviveTextRoundTrip() throws Exception {
        assertRoundTrip(NbtCodec.Tag.compound("",
            new NbtCodec.Tag("min", NbtCodec.Type.BYTE, Byte.MIN_VALUE),
            new NbtCodec.Tag("short", NbtCodec.Type.SHORT, (short) -12),
            new NbtCodec.Tag("big", NbtCodec.Type.LONG, Long.MAX_VALUE),
            new NbtCodec.Tag("nan", NbtCodec.Type.FLOAT, Float.NaN),
            new NbtCodec.Tag("inf", NbtCodec.Type.DOUBLE, Double.NEGATIVE_INFINITY),
            new NbtCodec.Tag("tiny", NbtCodec.Type.DOUBLE, 1.0E-300),
            new NbtCodec.Tag("text \"quoted\"", NbtCodec.Type.STRING, "line1\nline2\ttab \\ back ünïcode 🌹"),
            new NbtCodec.Tag("empty", NbtCodec.Type.LIST, List.of()),
            new NbtCodec.Tag("emptyBytes", NbtCodec.Type.BYTE_ARRAY, new byte[0]),
            new NbtCodec.Tag("longs", NbtCodec.Type.LONG_ARRAY, new long[] {-1L, 0L, 9_000_000_000L}),
            new NbtCodec.Tag("nested", NbtCodec.Type.LIST, List.of(
                new NbtCodec.Tag("", NbtCodec.Type.LIST, List.of(new NbtCodec.Tag("", NbtCodec.Type.SHORT, (short) 1))),
                new NbtCodec.Tag("", NbtCodec.Type.LIST, List.of()))),
            new NbtCodec.Tag("arrays", NbtCodec.Type.LIST, List.of(
                new NbtCodec.Tag("", NbtCodec.Type.INT_ARRAY, new int[] {1, 2}),
                new NbtCodec.Tag("", NbtCodec.Type.INT_ARRAY, new int[] {}))),
            new NbtCodec.Tag("deep", NbtCodec.Type.COMPOUND, List.of(
                new NbtCodec.Tag("inner", NbtCodec.Type.COMPOUND, List.of())))));
    }

    @Test void syntaxErrorsReportLineAndColumn() {
        String broken = "rbinbt \"rbi:demo\" {\n  \"x\": int = 4i;\n  \"y\": int = 5i\n}\n";
        RbiNbtFormat.SyntaxException error = assertThrows(RbiNbtFormat.SyntaxException.class, () -> format.parse(broken));
        assertEquals(4, error.line(), error.getMessage());
        assertTrue(error.getMessage().contains("Expected ';'"), error.getMessage());

        var badNumber = assertThrows(RbiNbtFormat.SyntaxException.class,
            () -> format.parse("rbinbt \"a\" {\n\"n\": int = 12x;\n}"));
        assertEquals(2, badNumber.line());
        assertTrue(badNumber.getMessage().contains("Invalid numeric literal"), badNumber.getMessage());

        var badType = assertThrows(RbiNbtFormat.SyntaxException.class,
            () -> format.parse("rbinbt \"a\" {\n  \"n\": integer = 1;\n}"));
        assertEquals(2, badType.line());
        assertTrue(badType.getMessage().contains("Unknown NBT type"));

        var mixed = assertThrows(RbiNbtFormat.SyntaxException.class,
            () -> format.parse("rbinbt \"a\" { \"l\": list = [1i, 2L]; }"));
        assertTrue(mixed.getMessage().contains("single tag type"), mixed.getMessage());

        assertThrows(RbiNbtFormat.SyntaxException.class, () -> format.parse(null));
        assertThrows(RbiNbtFormat.SyntaxException.class, () -> format.parse("{}"));
        assertThrows(RbiNbtFormat.SyntaxException.class, () -> format.parse("rbinbt \"a\" { } trailing"));
    }

    @Test void acceptsWindowsByteOrderMarkAndUnsuffixedScalars() {
        var doc = format.parse("\uFEFFrbinbt \"rbi:bom\" {\r\n  \"hp\": int = 20;\r\n}\r\n");
        assertEquals("rbi:bom", doc.id());
        assertEquals(20, doc.root().children().getFirst().value());
    }

    @Test void truncatedBinaryNbtFailsCleanly() throws Exception {
        byte[] full = codec.write(NbtCodec.Tag.compound("r", new NbtCodec.Tag("s", NbtCodec.Type.STRING, "hello")),
            NbtCodec.Compression.NONE);
        for (int cut = 1; cut < full.length; cut++) {
            byte[] partial = java.util.Arrays.copyOf(full, cut);
            assertThrows(java.io.IOException.class, () -> codec.read(new java.io.ByteArrayInputStream(partial)), "cut at " + cut);
        }
        assertThrows(java.io.IOException.class, () -> codec.read(new java.io.ByteArrayInputStream(new byte[0])));
    }
}
