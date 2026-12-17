package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BakeryLightmapperTest {
    @Test
    void bakesFiniteTexelsAndRejectsInvalidSampleCount() {
        var baker = new BakeryLightmapper();
        var result = baker.bake(new BakeryLightmapper.Settings(16, 1, 2, true, false),
            new float[]{0, 1, 0}, new float[]{1, 0.9f, 0.8f}, new float[]{0.2f, 0.3f, 0.4f});
        assertEquals(16, result.resolution());
        assertEquals(16 * 16 * 4, result.texels().length);
        for (float texel : result.texels()) assertTrue(Float.isFinite(texel));
        assertFalse(result.probes().isEmpty());

        assertThrows(IllegalArgumentException.class, () ->
            baker.bake(new BakeryLightmapper.Settings(16, 0, 0, false, false),
                new float[]{0, 1, 0}, new float[]{1, 1, 1}, new float[]{1, 1, 1}));
    }
}
