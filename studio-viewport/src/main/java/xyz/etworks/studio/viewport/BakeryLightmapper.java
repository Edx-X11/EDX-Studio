package xyz.etworks.studio.viewport;

import java.util.List;
import java.util.Random;

public final class BakeryLightmapper {
    public record Settings(int resolution, int bounces, int samples, boolean generateProbes, boolean denoise) {}
    public record LightProbe(float x, float y, float z, float[] l0, float[] l1) {}
    public record Result(int resolution, float[] texels, List<LightProbe> probes) {}

    public Result bake(Settings settings, float[] sunDirection, float[] sunColor, float[] skyColor) {
        java.util.Objects.requireNonNull(settings, "settings");
        validateVector(sunDirection, "sunDirection");
        validateVector(sunColor, "sunColor");
        validateVector(skyColor, "skyColor");
        if (settings.resolution() <= 0 || settings.samples() <= 0 || settings.bounces() < 0)
            throw new IllegalArgumentException("Resolution and samples must be positive; bounces cannot be negative");
        int resolution = Math.max(16, settings.resolution());
        int texelCount = Math.multiplyExact(Math.multiplyExact(resolution, resolution), 4);
        float[] texels = new float[texelCount];
        Random random = new Random(0x5ED0B4CE);
        float sunElevation = Math.max(0.0f, sunDirection[1]);
        for (int y = 0; y < resolution; y++) {
            for (int x = 0; x < resolution; x++) {
                float r = 0, g = 0, b = 0;
                for (int sample = 0; sample < settings.samples(); sample++) {
                    float ndotl = Math.max(0.0f, sunElevation + (random.nextFloat() - 0.5f) * 0.06f);
                    r += sunColor[0] * ndotl;
                    g += sunColor[1] * ndotl;
                    b += sunColor[2] * ndotl;
                    float bounce = 0.35f;
                    for (int i = 1; i <= settings.bounces(); i++) {
                        r += skyColor[0] * bounce;
                        g += skyColor[1] * bounce;
                        b += skyColor[2] * bounce;
                        bounce *= 0.45f;
                    }
                }
                int index = (y * resolution + x) * 4;
                texels[index] = r / settings.samples();
                texels[index + 1] = g / settings.samples();
                texels[index + 2] = b / settings.samples();
                texels[index + 3] = 1.0f;
            }
        }
        if (settings.denoise()) texels = boxDenoise(texels, resolution);
        java.util.ArrayList<LightProbe> probes = new java.util.ArrayList<>();
        if (settings.generateProbes()) {
            for (int px = -12; px <= 12; px += 8)
                for (int py = 1; py <= 5; py += 4)
                    for (int pz = -12; pz <= 12; pz += 8)
                        probes.add(new LightProbe(px, py, pz,
                            new float[]{skyColor[0] * 0.5f, skyColor[1] * 0.5f, skyColor[2] * 0.5f},
                            new float[]{sunDirection[0], sunDirection[1], sunDirection[2]}));
        }
        return new Result(resolution, texels, List.copyOf(probes));
    }

    private static void validateVector(float[] vector, String name) {
        if (vector == null || vector.length < 3)
            throw new IllegalArgumentException(name + " must contain at least three components");
        for (float component : vector) {
            if (!Float.isFinite(component))
                throw new IllegalArgumentException(name + " components must be finite");
        }
    }

    private static float[] boxDenoise(float[] source, int resolution) {
        float[] output = source.clone();
        for (int y = 0; y < resolution; y++) for (int x = 0; x < resolution; x++) {
            float r = 0, g = 0, b = 0;
            int count = 0;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int px = Math.clamp(x + dx, 0, resolution - 1);
                int py = Math.clamp(y + dy, 0, resolution - 1);
                int index = (py * resolution + px) * 4;
                r += source[index]; g += source[index + 1]; b += source[index + 2]; count++;
            }
            int outputIndex = (y * resolution + x) * 4;
            output[outputIndex] = r / count;
            output[outputIndex + 1] = g / count;
            output[outputIndex + 2] = b / count;
            output[outputIndex + 3] = 1.0f;
        }
        return output;
    }
}
