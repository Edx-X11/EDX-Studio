package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class LightmapBakeControllerTest {
    @Test void appliesCompletedAtlasAndReportsProgress() {
        var applied = new AtomicReference<BakeryLightmapper.Result>();
        var progress = new java.util.concurrent.atomic.AtomicInteger();
        var controller = new LightmapBakeController();
        var result = controller.bake(new BakeryLightmapper.Settings(16, 2, 4, true, true),
            new float[]{0, 1, 0}, new float[]{1, .8f, .7f}, new float[]{.3f, .4f, .5f},
            progress::set, applied::set).join();
        assertSame(result, applied.get());
        assertEquals(100, progress.get());
        assertFalse(result.probes().isEmpty());
        assertEquals(9, result.probes().get(0).l1().length);
    }
}
