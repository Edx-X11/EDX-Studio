package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ViewportCpuFallbackTest {
    @AfterEach void reset() { ViewportWidget.setPreferCpuPreview(false); }

    @Test void requestedCpuPreviewNeverTouchesOpenGl() throws Exception {
        ViewportWidget.setPreferCpuPreview(true);
        assertTrue(ViewportWidget.cpuPreviewRequested());
        List<String> logs = new ArrayList<>();
        List<String> fallbacks = new ArrayList<>();
        AtomicReference<ViewportWidget> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            ViewportWidget widget = new ViewportWidget(StudioTheme.ROSE_DARK, logs::add, null);
            widget.setFallbackListener(fallbacks::add);
            widget.setEntities(List.of("Terrain", "Player"));
            widget.setShadingMode(ViewportWidget.ShadingMode.WIREFRAME);
            widget.setEnvironment(EnvironmentSettings.defaults());
            widget.switchToCpuPreview("again");
            widget.stop();
            ref.set(widget);
        });
        ViewportWidget widget = ref.get();
        assertTrue(widget.usingCpuPreview());
        assertEquals("CPU preview selected", widget.fallbackReason());
        assertTrue(widget.rendererDescription().startsWith("CPU preview"));
        assertEquals(List.of("CPU preview selected"), fallbacks, "late listeners still hear about the fallback once");
        assertTrue(logs.getFirst().contains("deterministic CPU scene preview"));
    }

    @Test void headlessHostsFallBackWithoutExceptions() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(java.awt.GraphicsEnvironment.isHeadless());
        AtomicReference<ViewportWidget> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> ref.set(new ViewportWidget(StudioTheme.ROSE_DAWN, null, null)));
        assertTrue(ref.get().usingCpuPreview());
        assertEquals("No display available", ref.get().fallbackReason());
    }
}
