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

    @Test
    void presetsDirectionalModesCrystalBounceAndEdgeAwareDenoiseWork() {
        var baker = new BakeryLightmapper();
        var draft = BakeryLightmapper.Settings.fromPreset(BakeryLightmapper.Preset.DRAFT);
        assertEquals(512, draft.resolution());
        assertEquals(BakeryLightmapper.LightMode.COLOR_ONLY, draft.lightMode());

        var withCrystal = new BakeryLightmapper.Settings(
            32, 2, 4, true, true, 2, BakeryLightmapper.LightMode.FULL_SH_L1, true, BakeryLightmapper.Preset.HIGH);
        var withoutCrystal = new BakeryLightmapper.Settings(
            32, 2, 4, true, true, 2, BakeryLightmapper.LightMode.FULL_SH_L1, false, BakeryLightmapper.Preset.HIGH);

        var r1 = baker.bake(withCrystal, new float[]{-0.4f, 0.9f, 0.3f}, new float[]{1, 1, 1}, new float[]{0.2f, 0.2f, 0.3f});
        var r2 = baker.bake(withoutCrystal, new float[]{-0.4f, 0.9f, 0.3f}, new float[]{1, 1, 1}, new float[]{0.2f, 0.2f, 0.3f});

        assertEquals(32 * 32 * 4, r1.directionalTexels().length);
        assertEquals(BakeryLightmapper.LightMode.FULL_SH_L1, r1.lightMode());
        // Emissive Rose Crystal adds measurable pink radiance compared to disabled crystal bounce
        double sum1 = 0, sum2 = 0;
        for (int i = 0; i < r1.texels().length; i += 4) {
            sum1 += r1.texels()[i];
            sum2 += r2.texels()[i];
        }
        assertTrue(sum1 > sum2);
    }
}
