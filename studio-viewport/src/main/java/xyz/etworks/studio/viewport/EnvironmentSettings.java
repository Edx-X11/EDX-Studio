package xyz.etworks.studio.viewport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Serializable RBI Atmos, skybox, HDRI/cubemap, fog, weather, and post-processing parameters. */
public record EnvironmentSettings(
    SkyMode skyMode,
    int minuteOfDay,
    String zenith,
    String horizon,
    float exposure,
    float rotationDegrees,
    String tint,
    float fogDensity,
    float fogHeight,
    float cloudDensity,
    float cloudSpeed,
    Weather weather,
    float bloomIntensity,
    float bloomThreshold,
    boolean acesToneMapping,
    float ambientOcclusion,
    float vignette,
    String cubemapPath
) {
    public enum SkyMode { RBI_ATMOS, CUSTOM_CUBEMAP, STUDIO_GRADIENT }
    public enum Weather { CLEAR, RAIN, SNOW, ROSE_PETALS }

    public EnvironmentSettings {
        Objects.requireNonNull(skyMode);
        Objects.requireNonNull(weather);
        minuteOfDay = Math.floorMod(minuteOfDay, 1440);
        exposure = clamp(exposure, 0, 16);
        rotationDegrees = clamp(rotationDegrees, 0, 360);
        fogDensity = clamp(fogDensity, 0, 1);
        cloudDensity = clamp(cloudDensity, 0, 1);
        cloudSpeed = clamp(cloudSpeed, 0, 100);
        bloomIntensity = clamp(bloomIntensity, 0, 16);
        bloomThreshold = clamp(bloomThreshold, 0, 16);
        ambientOcclusion = clamp(ambientOcclusion, 0, 1);
        vignette = clamp(vignette, 0, 1);
        fogHeight = Float.isFinite(fogHeight) ? fogHeight : 0;
        cubemapPath = cubemapPath == null ? "" : cubemapPath.trim();
    }

    public EnvironmentSettings(
        SkyMode skyMode, int minuteOfDay, String zenith, String horizon,
        float exposure, float rotationDegrees, String tint, float fogDensity, float fogHeight,
        float cloudDensity, float cloudSpeed, Weather weather, float bloomIntensity,
        float bloomThreshold, boolean acesToneMapping, float ambientOcclusion, float vignette
    ) {
        this(skyMode, minuteOfDay, zenith, horizon, exposure, rotationDegrees, tint, fogDensity,
            fogHeight, cloudDensity, cloudSpeed, weather, bloomIntensity, bloomThreshold,
            acesToneMapping, ambientOcclusion, vignette, "");
    }

    public static EnvironmentSettings defaults() {
        return new EnvironmentSettings(
            SkyMode.RBI_ATMOS, 6 * 60 + 16, "#372A58", "#E8A777",
            1.0f, 0.0f, "#FFFFFF", 0.0f, 0.0f, 0.25f, 1.0f,
            Weather.CLEAR, 0.4f, 1.0f, true, 0.35f, 0.1f, ""
        );
    }

    public EnvironmentSettings withTime(int minutes) {
        return new EnvironmentSettings(
            skyMode, minutes, zenith, horizon, exposure, rotationDegrees, tint,
            fogDensity, fogHeight, cloudDensity, cloudSpeed, weather,
            bloomIntensity, bloomThreshold, acesToneMapping, ambientOcclusion, vignette, cubemapPath
        );
    }

    public EnvironmentSettings withCubemapPath(String path) {
        return new EnvironmentSettings(
            skyMode, minuteOfDay, zenith, horizon, exposure, rotationDegrees, tint,
            fogDensity, fogHeight, cloudDensity, cloudSpeed, weather,
            bloomIntensity, bloomThreshold, acesToneMapping, ambientOcclusion, vignette, path
        );
    }

    public float[] horizonRgb() {
        return rgb(skyMode == SkyMode.RBI_ATMOS ? atmosHorizon(minuteOfDay) : horizon);
    }

    public float[] zenithRgb() {
        return rgb(skyMode == SkyMode.RBI_ATMOS ? atmosZenith(minuteOfDay) : zenith);
    }

    /** Returns deterministic horizon/zenith interpolation as linearized display RGB. */
    public float[] colorAtElevation(float elevation) {
        float t = clamp(elevation, 0, 1);
        float[] a = horizonRgb(), b = zenithRgb();
        float[] tintRgb = rgb(tint);
        float[] out = new float[]{
            mix(a[0], b[0], t) * tintRgb[0],
            mix(a[1], b[1], t) * tintRgb[1],
            mix(a[2], b[2], t) * tintRgb[2]
        };
        return applyPostProcessing(out);
    }

    public float[] sunDirection() {
        double angle = ((minuteOfDay / 1440.0) * 2.0 * Math.PI) - Math.PI / 2.0;
        float x = (float) Math.cos(angle);
        float y = (float) Math.sin(angle);
        float z = 0.25f;
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        return new float[]{x / len, y / len, z / len};
    }

    public boolean isNight() {
        return minuteOfDay < 330 || minuteOfDay >= 1170;
    }

    public float[] sunColor() {
        float daylight = (float) Math.max(0, Math.sin(Math.PI * (minuteOfDay / 1440.0)));
        float dawn = (float) Math.exp(-Math.pow((minuteOfDay - 6 * 60.0) / 120, 2));
        return new float[]{
            mix(0.42f, 1.0f, daylight),
            mix(0.24f, 0.82f, daylight),
            mix(0.46f, 0.74f, daylight) * (1 - 0.25f * dawn)
        };
    }

    public float[] applyPostProcessing(float[] linearRgb) {
        float r = linearRgb[0] * exposure;
        float g = linearRgb[1] * exposure;
        float b = linearRgb[2] * exposure;
        if (bloomIntensity > 0f) {
            float luma = 0.2126f * r + 0.7152f * g + 0.0722f * b;
            float excess = Math.max(0f, luma - bloomThreshold);
            float boost = excess * bloomIntensity * 0.25f;
            r += boost;
            g += boost;
            b += boost;
        }
        if (acesToneMapping) {
            r = aces(r);
            g = aces(g);
            b = aces(b);
        }
        return new float[]{clamp(r, 0f, 1f), clamp(g, 0f, 1f), clamp(b, 0f, 1f)};
    }

    private static float aces(float x) {
        float v = Math.max(0f, x);
        return (v * (2.51f * v + 0.03f)) / (v * (2.43f * v + 0.59f) + 0.14f);
    }

    public String toRbi() {
        return String.format(Locale.ROOT,
            "environment { sky_mode: %s; time: %d; zenith: \"%s\"; horizon: \"%s\"; exposure: %.3f; rotation: %.3f; tint: \"%s\"; fog_density: %.4f; fog_height: %.3f; cloud_density: %.3f; cloud_speed: %.3f; weather: %s; bloom: %.3f; bloom_threshold: %.3f; aces: %s; ao: %.3f; vignette: %.3f; cubemap: \"%s\"; }%n",
            skyMode.name().toLowerCase(Locale.ROOT), minuteOfDay, zenith, horizon,
            exposure, rotationDegrees, tint, fogDensity, fogHeight, cloudDensity, cloudSpeed,
            weather.name().toLowerCase(Locale.ROOT), bloomIntensity, bloomThreshold,
            acesToneMapping, ambientOcclusion, vignette, cubemapPath.replace("\"", "\\\""));
    }

    public void saveToScene(Path sceneFile) throws IOException {
        Path absolute = sceneFile.toAbsolutePath();
        Files.createDirectories(absolute.getParent());
        String source = Files.exists(absolute) ? Files.readString(absolute) : "";
        var block = Pattern.compile("(?s)\\benvironment\\s*\\{.*?}");
        String updated = block.matcher(source).find()
            ? block.matcher(source).replaceFirst(java.util.regex.Matcher.quoteReplacement(toRbi()))
            : source + (source.isBlank() ? "" : "\n") + toRbi();
        Files.writeString(absolute, updated);
    }

    private static String atmosHorizon(int m) {
        if (m >= 300 && m <= 480) return "#E8A777";
        if (m >= 960 && m <= 1140) return "#E88A91";
        if (m > 1140 || m < 300) return "#211936";
        return "#9AB9D9";
    }

    private static String atmosZenith(int m) {
        if (m >= 300 && m <= 480) return "#372A58";
        if (m >= 960 && m <= 1140) return "#4A2759";
        if (m > 1140 || m < 300) return "#0D0916";
        return "#3B6FB6";
    }

    private static float[] rgb(String c) {
        try {
            int v = Integer.parseInt(c.replace("#", ""), 16);
            return new float[]{((v >> 16) & 255) / 255f, ((v >> 8) & 255) / 255f, (v & 255) / 255f};
        } catch (RuntimeException ex) {
            return new float[]{1, 1, 1};
        }
    }

    private static float clamp(float v, float a, float b) {
        if (!Float.isFinite(v)) return a;
        return Math.max(a, Math.min(b, v));
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
