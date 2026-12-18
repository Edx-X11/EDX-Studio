package xyz.etworks.studio.viewport;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * Clean-room CPU GI lightmapper with Draft/High/Ultra presets, chart padding,
 * Color/DominantDir/Full-SH-L1 modes, emissive Rose Crystal bounce light, and edge-aware denoising.
 */
public final class BakeryLightmapper {
    public enum Preset {
        DRAFT(512, 1, 16, 2, LightMode.COLOR_ONLY, false, false),
        HIGH(1024, 2, 64, 4, LightMode.DOMINANT_DIR, true, true),
        ULTRA(2048, 4, 128, 8, LightMode.FULL_SH_L1, true, true);

        public final int resolution;
        public final int bounces;
        public final int samples;
        public final int chartPadding;
        public final LightMode lightMode;
        public final boolean generateProbes;
        public final boolean denoise;

        Preset(int resolution, int bounces, int samples, int chartPadding,
               LightMode lightMode, boolean generateProbes, boolean denoise) {
            this.resolution = resolution;
            this.bounces = bounces;
            this.samples = samples;
            this.chartPadding = chartPadding;
            this.lightMode = lightMode;
            this.generateProbes = generateProbes;
            this.denoise = denoise;
        }
    }

    public enum LightMode { COLOR_ONLY, DOMINANT_DIR, FULL_SH_L1 }

    public record Settings(
        int resolution,
        int bounces,
        int samples,
        boolean generateProbes,
        boolean denoise,
        int chartPadding,
        LightMode lightMode,
        boolean roseCrystalBounce,
        Preset preset
    ) {
        public Settings {
            lightMode = Objects.requireNonNullElse(lightMode, LightMode.FULL_SH_L1);
            preset = Objects.requireNonNullElse(preset, Preset.HIGH);
            if (chartPadding < 0 || chartPadding > 64) {
                throw new IllegalArgumentException("Chart padding must be between 0 and 64");
            }
        }

        public Settings(int resolution, int bounces, int samples, boolean generateProbes, boolean denoise) {
            this(resolution, bounces, samples, generateProbes, denoise, 4,
                generateProbes ? LightMode.FULL_SH_L1 : LightMode.COLOR_ONLY, true, Preset.HIGH);
        }

        public static Settings fromPreset(Preset preset) {
            Objects.requireNonNull(preset, "preset");
            return new Settings(preset.resolution, preset.bounces, preset.samples,
                preset.generateProbes, preset.denoise, preset.chartPadding,
                preset.lightMode, true, preset);
        }
    }

    /** l0 is RGB; l1 stores RGB for each of the three first-order SH axes. */
    public record LightProbe(float x, float y, float z, float[] l0, float[] l1) {
        public LightProbe { l0 = l0.clone(); l1 = l1.clone(); }
        @Override public float[] l0() { return l0.clone(); }
        @Override public float[] l1() { return l1.clone(); }
    }

    public record Result(
        int resolution,
        float[] texels,
        float[] directionalTexels,
        List<LightProbe> probes,
        LightMode lightMode,
        int chartPadding
    ) {
        public Result {
            texels = texels.clone();
            directionalTexels = directionalTexels == null ? new float[0] : directionalTexels.clone();
            probes = List.copyOf(probes);
            lightMode = Objects.requireNonNullElse(lightMode, LightMode.COLOR_ONLY);
        }

        public Result(int resolution, float[] texels, List<LightProbe> probes) {
            this(resolution, texels, new float[0], probes,
                probes.isEmpty() ? LightMode.COLOR_ONLY : LightMode.FULL_SH_L1, 0);
        }

        @Override public float[] texels() { return texels.clone(); }
        @Override public float[] directionalTexels() { return directionalTexels.clone(); }
    }

    private static final float CRYSTAL_X = -1.5f;
    private static final float CRYSTAL_Y = 1.4f;
    private static final float CRYSTAL_Z = 0.0f;
    private static final float[] CRYSTAL_EMISSIVE = {0.957f * 1.45f, 0.447f * 1.45f, 0.714f * 1.45f};

    public Result bake(Settings settings, float[] sunDirection, float[] sunColor, float[] skyColor) {
        return bake(settings, sunDirection, sunColor, skyColor, ignored -> {});
    }

    public CompletableFuture<Result> bakeAsync(Settings settings, float[] sunDirection, float[] sunColor,
                                                float[] skyColor, IntConsumer progressPercent) {
        return CompletableFuture.supplyAsync(() -> bake(settings, sunDirection, sunColor, skyColor, progressPercent));
    }

    public Result bake(Settings settings, float[] sunDirection, float[] sunColor, float[] skyColor,
                       IntConsumer progressPercent) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(progressPercent, "progressPercent");
        validateVector(sunDirection, "sunDirection");
        validateVector(sunColor, "sunColor");
        validateVector(skyColor, "skyColor");
        if (settings.resolution() <= 0 || settings.samples() <= 0 || settings.bounces() < 0)
            throw new IllegalArgumentException("Resolution and samples must be positive; bounces cannot be negative");

        int resolution = Math.max(16, settings.resolution());
        int padding = Math.min(settings.chartPadding(), Math.max(0, resolution / 8));
        int texelCount = Math.multiplyExact(Math.multiplyExact(resolution, resolution), 4);
        float[] texels = new float[texelCount];
        float[] targetTexels = texels;
        boolean wantDir = settings.lightMode() != LightMode.COLOR_ONLY;
        float[] directional = wantDir ? new float[texelCount] : new float[0];
        float[] dirNorm = normalize(sunDirection);
        float sunElevation = Math.max(0.0f, dirNorm[1]);
        AtomicInteger completedRows = new AtomicInteger();
        AtomicInteger reportedProgress = new AtomicInteger();

        java.util.stream.IntStream.range(0, resolution).parallel().forEach(y -> {
            int activeSpan = Math.max(1, resolution - 2 * padding);
            int innerY = Math.clamp(y - padding, 0, activeSpan - 1);
            float worldZ = (innerY / (float) Math.max(1, activeSpan - 1) - 0.5f) * 40.0f;

            for (int x = 0; x < resolution; x++) {
                int innerX = Math.clamp(x - padding, 0, activeSpan - 1);
                float worldX = (innerX / (float) Math.max(1, activeSpan - 1) - 0.5f) * 40.0f;

                float r = 0, g = 0, b = 0;
                float dxAcc = 0, dyAcc = 0, dzAcc = 0;
                Random random = new Random(0x5ED0B4CEL ^ ((long) innerY << 32) ^ innerX);

                float crystalDx = CRYSTAL_X - worldX;
                float crystalDy = CRYSTAL_Y;
                float crystalDz = CRYSTAL_Z - worldZ;
                float crystalDistSq = crystalDx * crystalDx + crystalDy * crystalDy + crystalDz * crystalDz + 0.6f;
                float crystalDist = (float) Math.sqrt(crystalDistSq);
                float crystalAtten = settings.roseCrystalBounce() ? (1.8f / crystalDistSq) : 0.0f;

                for (int sample = 0; sample < settings.samples(); sample++) {
                    float ndotl = Math.max(0.0f, sunElevation + (random.nextFloat() - 0.5f) * 0.06f);
                    float sr = sunColor[0] * ndotl;
                    float sg = sunColor[1] * ndotl;
                    float sb = sunColor[2] * ndotl;

                    float bounce = 0.35f;
                    for (int i = 1; i <= settings.bounces(); i++) {
                        sr += skyColor[0] * bounce;
                        sg += skyColor[1] * bounce;
                        sb += skyColor[2] * bounce;
                        if (settings.roseCrystalBounce()) {
                            float crystalBounce = crystalAtten * bounce * 1.15f;
                            sr += CRYSTAL_EMISSIVE[0] * crystalBounce;
                            sg += CRYSTAL_EMISSIVE[1] * crystalBounce;
                            sb += CRYSTAL_EMISSIVE[2] * crystalBounce;
                        }
                        bounce *= 0.45f;
                    }
                    if (settings.roseCrystalBounce()) {
                        float directCrystal = crystalAtten * Math.max(0.1f, crystalDy / crystalDist);
                        sr += CRYSTAL_EMISSIVE[0] * directCrystal;
                        sg += CRYSTAL_EMISSIVE[1] * directCrystal;
                        sb += CRYSTAL_EMISSIVE[2] * directCrystal;
                    }

                    r += sr;
                    g += sg;
                    b += sb;

                    if (wantDir) {
                        float sunWeight = (sr + sg + sb) + 0.001f;
                        float cw = crystalAtten * 2.0f;
                        dxAcc += dirNorm[0] * sunWeight + (crystalDx / crystalDist) * cw;
                        dyAcc += dirNorm[1] * sunWeight + (crystalDy / crystalDist) * cw;
                        dzAcc += dirNorm[2] * sunWeight + (crystalDz / crystalDist) * cw;
                    }
                }
                int index = (y * resolution + x) * 4;
                targetTexels[index] = r / settings.samples();
                targetTexels[index + 1] = g / settings.samples();
                targetTexels[index + 2] = b / settings.samples();
                targetTexels[index + 3] = 1.0f;

                if (wantDir) {
                    float[] dn = normalize(new float[]{dxAcc, Math.max(0.05f, dyAcc), dzAcc});
                    directional[index] = dn[0] * 0.5f + 0.5f;
                    directional[index + 1] = dn[1] * 0.5f + 0.5f;
                    directional[index + 2] = dn[2] * 0.5f + 0.5f;
                    directional[index + 3] = 1.0f;
                }
            }
            int percent = completedRows.incrementAndGet() * 100 / resolution;
            reportedProgress.accumulateAndGet(percent, Math::max);
            progressPercent.accept(reportedProgress.get());
        });

        if (settings.denoise()) {
            texels = edgeAwareDenoise(texels, resolution);
        }

        List<LightProbe> probes = new ArrayList<>();
        if (settings.generateProbes() || settings.lightMode() == LightMode.FULL_SH_L1) {
            for (int px = -12; px <= 12; px += 8) {
                for (int py = 1; py <= 5; py += 4) {
                    for (int pz = -12; pz <= 12; pz += 8) {
                        float dx = CRYSTAL_X - px;
                        float dy = CRYSTAL_Y - py;
                        float dz = CRYSTAL_Z - pz;
                        float distSq = dx * dx + dy * dy + dz * dz + 1.0f;
                        float cFactor = settings.roseCrystalBounce() ? 1.5f / distSq : 0f;
                        float[] l0 = new float[]{
                            skyColor[0] * 0.5f + CRYSTAL_EMISSIVE[0] * cFactor,
                            skyColor[1] * 0.5f + CRYSTAL_EMISSIVE[1] * cFactor,
                            skyColor[2] * 0.5f + CRYSTAL_EMISSIVE[2] * cFactor
                        };
                        float[] l1 = settings.lightMode() == LightMode.COLOR_ONLY ? new float[9] : new float[]{
                            sunColor[0] * dirNorm[0] * 0.488603f, sunColor[1] * dirNorm[0] * 0.488603f, sunColor[2] * dirNorm[0] * 0.488603f,
                            sunColor[0] * dirNorm[1] * 0.488603f, sunColor[1] * dirNorm[1] * 0.488603f, sunColor[2] * dirNorm[1] * 0.488603f,
                            sunColor[0] * dirNorm[2] * 0.488603f, sunColor[1] * dirNorm[2] * 0.488603f, sunColor[2] * dirNorm[2] * 0.488603f
                        };
                        probes.add(new LightProbe(px, py, pz, l0, l1));
                    }
                }
            }
        }
        return new Result(resolution, texels, directional, probes, settings.lightMode(), padding);
    }

    /** Edge-aware bilateral denoiser preserving luminance/color discontinuities. */
    static float[] edgeAwareDenoise(float[] source, int resolution) {
        float[] output = source.clone();
        final float sigmaColorSq = 0.04f;
        final float sigmaSpaceSq = 2.0f;
        for (int y = 0; y < resolution; y++) {
            for (int x = 0; x < resolution; x++) {
                int centerIdx = (y * resolution + x) * 4;
                float cr = source[centerIdx];
                float cg = source[centerIdx + 1];
                float cb = source[centerIdx + 2];
                float rAcc = 0, gAcc = 0, bAcc = 0, wAcc = 0;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int px = Math.clamp(x + dx, 0, resolution - 1);
                        int py = Math.clamp(y + dy, 0, resolution - 1);
                        int idx = (py * resolution + px) * 4;
                        float nr = source[idx], ng = source[idx + 1], nb = source[idx + 2];
                        float dr = nr - cr, dg = ng - cg, db = nb - cb;
                        float colorDistSq = dr * dr + dg * dg + db * db;
                        float spaceDistSq = dx * dx + dy * dy;
                        float w = (float) Math.exp(-spaceDistSq / sigmaSpaceSq - colorDistSq / sigmaColorSq);
                        rAcc += nr * w;
                        gAcc += ng * w;
                        bAcc += nb * w;
                        wAcc += w;
                    }
                }
                output[centerIdx] = rAcc / wAcc;
                output[centerIdx + 1] = gAcc / wAcc;
                output[centerIdx + 2] = bAcc / wAcc;
                output[centerIdx + 3] = 1.0f;
            }
        }
        return output;
    }

    private static float[] normalize(float[] v) {
        float len = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (len < 1e-6f) return new float[]{0f, 1f, 0f};
        return new float[]{v[0] / len, v[1] / len, v[2] / len};
    }

    private static void validateVector(float[] vector, String name) {
        if (vector == null || vector.length < 3)
            throw new IllegalArgumentException(name + " must contain at least three components");
        for (float component : vector) {
            if (!Float.isFinite(component))
                throw new IllegalArgumentException(name + " components must be finite");
        }
    }
}
