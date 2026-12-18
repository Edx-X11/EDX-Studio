package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VulkanDeviceProbeTest {
    @Test void disabledProbeFallsBackWithoutLoadingIcd() {
        String old = System.getProperty("edx.studio.disableVulkan");
        try {
            System.setProperty("edx.studio.disableVulkan", "true");
            var result = new VulkanDeviceProbe().probe();
            assertFalse(result.available());
            assertTrue(result.error().contains("disabled"));
        } finally {
            if (old == null) System.clearProperty("edx.studio.disableVulkan");
            else System.setProperty("edx.studio.disableVulkan", old);
        }
    }
    @Test void probeReturnsDeviceInfoOrCleanHeadlessFallback() {
        String old = System.getProperty("edx.studio.disableVulkan");
        try {
            System.clearProperty("edx.studio.disableVulkan");
            var result = new VulkanDeviceProbe().probe();
            if (result.available()) {
                assertFalse(result.devices().isEmpty());
                assertTrue(result.devices().stream().allMatch(d -> !d.name().isBlank() && d.apiVersion() > 0));
            } else assertFalse(result.error().isBlank());
        } finally { if (old != null) System.setProperty("edx.studio.disableVulkan", old); }
    }
}
