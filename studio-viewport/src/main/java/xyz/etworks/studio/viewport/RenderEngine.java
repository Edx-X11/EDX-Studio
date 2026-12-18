package xyz.etworks.studio.viewport;

import java.util.Objects;

public final class RenderEngine {
    public enum LightingMode { RTX_PATHTRACE, HYBRID_RTX, BAKED_ONLY }
    public record GpuCapabilities(String deviceName, boolean hardwareRayTracing, LightingMode activeMode) {}

    private GpuCapabilities capabilities = new GpuCapabilities("Uninitialized", false, LightingMode.BAKED_ONLY);

    public GpuCapabilities initializeVulkan() {
        VulkanDeviceProbe.Result result = new VulkanDeviceProbe().probe();
        if (!result.available()) capabilities = new GpuCapabilities("Vulkan unavailable: " + result.error(), false, LightingMode.BAKED_ONLY);
        else {
            VulkanDeviceProbe.Device device = result.devices().get(0);
            capabilities = new GpuCapabilities(device.name() + " (Vulkan " + device.apiVersionString() + ")",
                device.rayTracingPipeline(), LightingMode.BAKED_ONLY);
        }
        return capabilities;
    }

    public void setLightingMode(LightingMode mode) {
        Objects.requireNonNull(mode);
        // Capability detection is not a renderer. Keep the active mode on the
        // deterministic CPU path until an actual Vulkan rendering pipeline exists.
        capabilities = new GpuCapabilities(capabilities.deviceName(), capabilities.hardwareRayTracing, LightingMode.BAKED_ONLY);
    }

    public GpuCapabilities getCapabilities() { return capabilities; }
    public void shutdown() {}
}
