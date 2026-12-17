package xyz.etworks.studio.viewport;

import java.util.Objects;

public final class RenderEngine {
    public enum LightingMode { RTX_PATHTRACE, HYBRID_RTX, BAKED_ONLY }
    public record GpuCapabilities(String deviceName, boolean hardwareRayTracing, LightingMode activeMode) {}

    private LightingMode requested = LightingMode.HYBRID_RTX;
    private GpuCapabilities capabilities = new GpuCapabilities("Uninitialized", false, LightingMode.BAKED_ONLY);

    public GpuCapabilities initializeVulkan() {
        boolean hasVulkan = !Boolean.getBoolean("edx.studio.disableVulkan");
        if (!hasVulkan) {
            capabilities = new GpuCapabilities("Software/Fallback", false, LightingMode.BAKED_ONLY);
            return capabilities;
        }
        try {
            Class.forName("org.lwjgl.vulkan.VK10");
            String os = System.getProperty("os.name", "").toLowerCase();
            String deviceName = os.contains("mac")
                ? "LWJGL Vulkan bindings / MoltenVK target"
                : "LWJGL Vulkan bindings";
            capabilities = new GpuCapabilities(deviceName, false, LightingMode.BAKED_ONLY);
        } catch (ClassNotFoundException exception) {
            capabilities = new GpuCapabilities("Vulkan backend not installed", false, LightingMode.BAKED_ONLY);
        }
        return capabilities;
    }

    public void setLightingMode(LightingMode mode) {
        requested = Objects.requireNonNull(mode);
        if (!capabilities.hardwareRayTracing && mode == LightingMode.RTX_PATHTRACE)
            requested = LightingMode.BAKED_ONLY;
        capabilities = new GpuCapabilities(capabilities.deviceName(), capabilities.hardwareRayTracing, requested);
    }

    public GpuCapabilities getCapabilities() { return capabilities; }
    public void shutdown() {}
}
