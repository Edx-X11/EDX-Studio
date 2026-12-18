package xyz.etworks.studio.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xyz.etworks.studio.crate.NbtCodec;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SchematicLoaderTest {
    @TempDir Path temp;

    @Test void spongeV2AndV3VarintPaletteRoundTrip() {
        var world = new SchematicLoader.VoxelWorld(2, 1, 2, java.util.List.of("minecraft:air", "minecraft:stone"), new int[]{0, 1, 1, 0});
        var loader = new SchematicLoader();
        Path v2 = temp.resolve("tiny-v2.schem");
        assertDoesNotThrow(() -> loader.writeSpongeV2(v2, world));
        var loadedV2 = assertDoesNotThrow(() -> loader.read(v2));
        assertEquals(world.width(), loadedV2.width());
        assertEquals(world.palette(), loadedV2.palette());
        assertArrayEquals(world.blocks(), loadedV2.blocks());

        Path v3 = temp.resolve("tiny-v3.schem");
        assertDoesNotThrow(() -> loader.writeSpongeV3(v3, world));
        var loadedV3 = assertDoesNotThrow(() -> loader.read(v3));
        assertEquals(world.palette(), loadedV3.palette());
        assertArrayEquals(world.blocks(), loadedV3.blocks());
    }

    @Test void classicMceditByteBlocksImportAndExport() {
        var root = NbtCodec.Tag.compound("Schematic",
            new NbtCodec.Tag("Width", NbtCodec.Type.SHORT, (short) 2),
            new NbtCodec.Tag("Height", NbtCodec.Type.SHORT, (short) 1),
            new NbtCodec.Tag("Length", NbtCodec.Type.SHORT, (short) 1),
            new NbtCodec.Tag("Blocks", NbtCodec.Type.BYTE_ARRAY, new byte[]{0, 1}));
        var loader = new SchematicLoader();
        var loaded = assertDoesNotThrow(() -> loader.read(root));
        assertArrayEquals(new int[]{0, 1}, loaded.blocks());
        assertEquals("legacy:block_1", loaded.palette().get(1));

        Path classicFile = temp.resolve("tiny.schematic");
        assertDoesNotThrow(() -> loader.writeClassic(classicFile, loaded));
        var reloaded = assertDoesNotThrow(() -> loader.read(classicFile));
        assertArrayEquals(new int[]{0, 1}, reloaded.blocks());
    }
}
