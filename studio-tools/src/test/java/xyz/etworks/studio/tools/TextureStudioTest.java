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
}
