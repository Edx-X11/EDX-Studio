package xyz.etworks.studio.tools;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TextureStudioTest {
    @Test
    void wrapMirrorAndNormalMap() {
        var studio = new TextureStudio(16, 16);
        studio.setWrapAroundTiling(true);
        studio.setMirrorAxes(true, false);
        studio.paintBrush(0, 0, 8, 2, 0xFFF472B6, 1.0f);
        int[] flat = studio.flatten();
        assertEquals(0xFFF472B6, flat[8 * 16]);
        assertEquals(0xFFF472B6, flat[8 * 16 + 15]);
    }

    @Test
    void additiveBlendAndNormalLength() {
        var studio = new TextureStudio(8, 8);
        studio.addLayer("Glow", TextureStudio.BlendMode.ADDITIVE, 1.0f);
        studio.paintBrush(1, 4, 4, 1, 0xFF404040, 1.0f);
        assertEquals(64, studio.flatten().length);
        assertEquals(64, studio.generateNormalMap(2.0f).length);
    }

    @Test
    void rgbaLayersAndNormalMapRemainExportable() throws Exception {
        var studio = new TextureStudio(4, 4);
        assertEquals(0, studio.flatten()[0] >>> 24);
        studio.addLayer("Paint", TextureStudio.BlendMode.NORMAL, 1.0f);
        studio.paintBrush(1, 1, 1, 0, 0xFFFF0000, 1.0f);
        assertEquals(0xFFFF0000, studio.flatten()[5]);
        int[] normals = studio.generateNormalMap(2f);
        assertEquals(16, normals.length);
        assertEquals(255, normals[5] >>> 24);
        assertTrue(java.util.Arrays.stream(normals).distinct().count() > 1, "Sobel map should encode the painted height edge");
        var path = java.nio.file.Files.createTempFile("edx-texture", ".png");
        try {
            studio.exportPng(path);
            var exported = javax.imageio.ImageIO.read(path.toFile());
            assertNotNull(exported);
            assertEquals(4, exported.getWidth());
            assertEquals(4, exported.getHeight());
        } finally { java.nio.file.Files.deleteIfExists(path); }
    }
}
