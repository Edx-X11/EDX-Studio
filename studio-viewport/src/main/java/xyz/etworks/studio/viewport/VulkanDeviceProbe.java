package xyz.etworks.studio.viewport;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.Configuration;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK11.vkEnumerateInstanceVersion;
import static org.lwjgl.vulkan.VK11.vkGetPhysicalDeviceFeatures2;
import static org.lwjgl.vulkan.VK13.VK_API_VERSION_1_3;
import static org.lwjgl.vulkan.KHRPortabilityEnumeration.*;
import static org.lwjgl.vulkan.KHRRayTracingPipeline.VK_KHR_RAY_TRACING_PIPELINE_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRAccelerationStructure.VK_KHR_ACCELERATION_STRUCTURE_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRDeferredHostOperations.VK_KHR_DEFERRED_HOST_OPERATIONS_EXTENSION_NAME;

/** Enumerates the installed Vulkan ICDs without creating a surface or device. */
public final class VulkanDeviceProbe {
    public record Device(String name, String driverVersion, String deviceType, int apiVersion, boolean rayTracingPipeline) {
        public String apiVersionString() {
            return VK_VERSION_MAJOR(apiVersion) + "." + VK_VERSION_MINOR(apiVersion) + "." + VK_VERSION_PATCH(apiVersion);
        }
    }
    public record Result(List<Device> devices, String error) {
        public Result { devices = List.copyOf(devices); }
        public boolean available() { return !devices.isEmpty(); }
        public static Result unavailable(String reason) { return new Result(List.of(), reason); }
    }

    public Result probe() {
        if (Boolean.getBoolean("edx.studio.disableVulkan")) return Result.unavailable("Vulkan probing disabled");
        // VkInstance initializes dispatch capabilities by enumerating device
        // extensions; large vendor driver lists can exceed LWJGL's 64 KiB default.
        if (Configuration.STACK_SIZE.get(64) < 512) Configuration.STACK_SIZE.set(512);
        VkInstance instance = null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBufferHolder version = new IntBufferHolder(stack);
            if (vkEnumerateInstanceVersion(version.buffer) != VK_SUCCESS || version.buffer.get(0) < VK_API_VERSION_1_3)
                return Result.unavailable("Vulkan 1.3 loader not available");
            boolean portability = instanceExtensions(stack).contains(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME);
            VkApplicationInfo app = VkApplicationInfo.calloc(stack).sType$Default()
                .pApplicationName(stack.UTF8("EDX-Studio")).applicationVersion(vkVersion())
                .pEngineName(stack.UTF8("EDX-Studio")).engineVersion(vkVersion())
                .apiVersion(VK_API_VERSION_1_3);
            VkInstanceCreateInfo create = VkInstanceCreateInfo.calloc(stack).sType$Default().pApplicationInfo(app);
            if (portability) create.flags(VK_INSTANCE_CREATE_ENUMERATE_PORTABILITY_BIT_KHR)
                .ppEnabledExtensionNames(stack.pointers(stack.UTF8(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME)));
            PointerBuffer out = stack.mallocPointer(1);
            int result = vkCreateInstance(create, null, out);
            if (result != VK_SUCCESS) return Result.unavailable("vkCreateInstance failed: " + result);
            instance = new VkInstance(out.get(0), create);
            IntBufferHolder count = new IntBufferHolder(stack);
            result = vkEnumeratePhysicalDevices(instance, count.buffer, null);
            if (result != VK_SUCCESS || count.buffer.get(0) == 0) return Result.unavailable("No Vulkan physical devices found");
            PointerBuffer physical = MemoryUtil.memAllocPointer(count.buffer.get(0));
            List<Device> devices = new ArrayList<>();
            try {
            result = vkEnumeratePhysicalDevices(instance, count.buffer, physical);
            if (result != VK_SUCCESS) return Result.unavailable("Physical-device enumeration failed: " + result);
            for (int n = 0; n < physical.capacity(); n++) {
                VkPhysicalDevice gpu = new VkPhysicalDevice(physical.get(n), instance);
                VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
                vkGetPhysicalDeviceProperties(gpu, properties);
                java.nio.IntBuffer extCount = stack.ints(0);
                if (vkEnumerateDeviceExtensionProperties(gpu, (String)null, extCount, null) != VK_SUCCESS) continue;
                VkExtensionProperties.Buffer extensions = VkExtensionProperties.calloc(extCount.get(0));
                try {
                if (vkEnumerateDeviceExtensionProperties(gpu, (String)null, extCount, extensions) != VK_SUCCESS) continue;
                boolean rayExt = false, accelExt = false, deferredExt = false;
                for (VkExtensionProperties ext : extensions) {
                    String name = ext.extensionNameString();
                    rayExt |= name.equals(VK_KHR_RAY_TRACING_PIPELINE_EXTENSION_NAME);
                    accelExt |= name.equals(VK_KHR_ACCELERATION_STRUCTURE_EXTENSION_NAME);
                    deferredExt |= name.equals(VK_KHR_DEFERRED_HOST_OPERATIONS_EXTENSION_NAME);
                }
                boolean rayFeature = false;
                if (rayExt && accelExt && deferredExt) {
                    VkPhysicalDeviceRayTracingPipelineFeaturesKHR ray = VkPhysicalDeviceRayTracingPipelineFeaturesKHR.calloc(stack).sType$Default();
                    VkPhysicalDeviceAccelerationStructureFeaturesKHR accel = VkPhysicalDeviceAccelerationStructureFeaturesKHR.calloc(stack).sType$Default();
                    ray.pNext(accel.address());
                    VkPhysicalDeviceFeatures2 features = VkPhysicalDeviceFeatures2.calloc(stack).sType$Default().pNext(ray.address());
                    vkGetPhysicalDeviceFeatures2(gpu, features);
                    rayFeature = ray.rayTracingPipeline() && accel.accelerationStructure();
                }
                int deviceType = properties.deviceType();
                boolean physicalGpu = deviceType == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU
                    || deviceType == VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU;
                if (properties.apiVersion() >= VK_API_VERSION_1_3)
                    devices.add(new Device(properties.deviceNameString(), Integer.toUnsignedString(properties.driverVersion()),
                        deviceTypeName(deviceType), properties.apiVersion(), physicalGpu && rayFeature));
                } finally { extensions.free(); }
            }
            } finally { MemoryUtil.memFree(physical); }
            return devices.isEmpty() ? Result.unavailable("No Vulkan 1.3 physical device found") : new Result(devices, "");
        } catch (Exception | LinkageError failure) {
            return Result.unavailable(failure.getClass().getSimpleName() + ": " + safeMessage(failure));
        } finally {
            if (instance != null) vkDestroyInstance(instance, null);
        }
    }

    /** Encodes the build version (for example 0.6.0) the way Vulkan drivers expect. */
    static int vkVersion() {
        String[] parts = xyz.etworks.studio.core.StudioVersion.current().split("[.-]");
        int[] numbers = new int[3];
        for (int i = 0; i < 3 && i < parts.length; i++) {
            try { numbers[i] = Integer.parseInt(parts[i]); } catch (NumberFormatException ignored) { }
        }
        return VK_MAKE_VERSION(numbers[0], numbers[1], numbers[2]);
    }

    private static String deviceTypeName(int type) {
        return switch (type) {
            case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> "Discrete GPU";
            case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> "Integrated GPU";
            case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> "Virtual GPU";
            case VK_PHYSICAL_DEVICE_TYPE_CPU -> "CPU device";
            default -> "Other";
        };
    }

    private static java.util.Set<String> instanceExtensions(MemoryStack stack) {
        IntBufferHolder count = new IntBufferHolder(stack);
        if (vkEnumerateInstanceExtensionProperties((String)null, count.buffer, null) != VK_SUCCESS) return java.util.Set.of();
        VkExtensionProperties.Buffer props = VkExtensionProperties.calloc(count.buffer.get(0));
        try {
        if (vkEnumerateInstanceExtensionProperties((String)null, count.buffer, props) != VK_SUCCESS) return java.util.Set.of();
        java.util.Set<String> names = new java.util.HashSet<>();
        for (VkExtensionProperties prop : props) names.add(prop.extensionNameString());
        return names;
        } finally { props.free(); }
    }
    private static String safeMessage(Throwable failure) { return failure.getMessage() == null ? "Vulkan loader unavailable" : failure.getMessage(); }
    private static final class IntBufferHolder { final java.nio.IntBuffer buffer; IntBufferHolder(MemoryStack s) { buffer = s.ints(0); } }
}
