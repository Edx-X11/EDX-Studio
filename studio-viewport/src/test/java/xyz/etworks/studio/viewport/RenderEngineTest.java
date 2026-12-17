package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RenderEngineTest {
    @Test
    void fallsBackToBakedWhenRtxIsUnavailable() {
        var engine = new RenderEngine();
        var capabilities = engine.initializeVulkan();
        assertNotNull(capabilities.deviceName());
        assertTrue(capabilities.deviceName().contains("Vulkan"));
        engine.setLightingMode(RenderEngine.LightingMode.RTX_PATHTRACE);
        assertEquals(RenderEngine.LightingMode.BAKED_ONLY,
            engine.getCapabilities().activeMode());
    }
}
