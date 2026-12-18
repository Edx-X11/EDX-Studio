package xyz.etworks.studio.tools;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import javax.imageio.ImageIO;

public final class TextureStudio {
    public enum BlendMode { NORMAL, MULTIPLY, SCREEN, OVERLAY, ADDITIVE }
    public record Layer(String name, int width, int height, int[] pixels, BlendMode mode, float opacity) {}

    private final int width;
    private final int height;
    private final List<MutableLayer> layers = new ArrayList<>();
    private boolean wrap;
    private boolean mirrorHorizontal;
    private boolean mirrorVertical;

    private static final class MutableLayer {
        final String name;
        final int[] pixels;
        BlendMode mode = BlendMode.NORMAL;
        float opacity = 1.0f;
        boolean visible = true;
        MutableLayer(String name, int width, int height) {
            this.name = name;
            pixels = new int[width * height];
        }
    }

    public TextureStudio(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Canvas dimensions must be positive");
        this.width = width;
        this.height = height;
        MutableLayer background = new MutableLayer("Background", width, height);
        layers.add(background);
    }

    public void addLayer(String name, BlendMode mode, float opacity) {
        MutableLayer layer = new MutableLayer(name, width, height);
        layer.mode = mode;
        layer.opacity = Math.clamp(opacity, 0.0f, 1.0f);
        layers.add(layer);
    }
    public void setWrapAroundTiling(boolean enabled) { wrap = enabled; }
    public void setMirrorAxes(boolean horizontal, boolean vertical) {
        mirrorHorizontal = horizontal;
        mirrorVertical = vertical;
    }
    public boolean isWrapAroundTiling() { return wrap; }
    public int width() { return width; }
    public int height() { return height; }
    public int layerCount() { return layers.size(); }
    public String layerName(int index) { return layers.get(index).name; }
    public void setLayerMode(int index, BlendMode mode) { layers.get(index).mode = java.util.Objects.requireNonNull(mode); }
    public void setLayerOpacity(int index, float opacity) { layers.get(index).opacity = Math.clamp(opacity, 0.0f, 1.0f); }
    public void setLayerVisible(int index, boolean visible) { layers.get(index).visible = visible; }
    public void exportPng(Path path) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, flatten(), 0, width);
        ImageIO.write(image, "png", path.toFile());
    }

    /** Returns a snapshot of the current composited texture as PNG bytes. */
    public byte[] pngBytes() throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, flatten(), 0, width);
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (!ImageIO.write(image, "png", output)) throw new IOException("PNG writer is unavailable");
            return output.toByteArray();
        }
    }

    public void paintBrush(int layerIndex, int cx, int cy, int radius, int argb, float hardness) {
        if (layerIndex < 0 || layerIndex >= layers.size()) throw new IndexOutOfBoundsException("Layer index");
        MutableLayer layer = layers.get(layerIndex);
        stamp(layer, cx, cy, radius, argb, hardness);
        if (mirrorHorizontal) stamp(layer, width - 1 - cx, cy, radius, argb, hardness);
        if (mirrorVertical) stamp(layer, cx, height - 1 - cy, radius, argb, hardness);
        if (mirrorHorizontal && mirrorVertical)
            stamp(layer, width - 1 - cx, height - 1 - cy, radius, argb, hardness);
    }

    private void stamp(MutableLayer layer, int cx, int cy, int radius, int argb, float hardness) {
        float alpha = ((argb >>> 24) & 0xff) / 255.0f;
        int red = (argb >>> 16) & 0xff;
        int green = (argb >>> 8) & 0xff;
        int blue = argb & 0xff;
        int radiusSquared = radius * radius;
        for (int dy = -radius; dy <= radius; dy++) for (int dx = -radius; dx <= radius; dx++) {
            int distanceSquared = dx * dx + dy * dy;
            if (distanceSquared > radiusSquared) continue;
            int x = cx + dx;
            int y = cy + dy;
            if (wrap) {
                x = Math.floorMod(x, width);
                y = Math.floorMod(y, height);
            } else if (x < 0 || x >= width || y < 0 || y >= height) continue;
            float distance = (float) Math.sqrt(distanceSquared) / Math.max(1, radius);
            float falloff = distance <= hardness ? 1.0f : Math.max(0.0f, 1.0f - (distance - hardness) / (1.0f - hardness));
            int index = y * width + x;
            float sourceAlpha = alpha * falloff;
            layer.pixels[index] = alphaOver(layer.pixels[index], red, green, blue, sourceAlpha);
        }
    }

    public int[] flatten() {
        int[] result = new int[width * height];
        for (MutableLayer layer : layers) {
            if (!layer.visible || layer.opacity <= 0.0f) continue;
            for (int i = 0; i < result.length; i++) {
                int top = layer.pixels[i];
                float topAlpha = ((top >>> 24) & 0xff) / 255.0f * layer.opacity;
                if (topAlpha <= 0.0f) continue;
                int bottom = result[i];
                int bottomRed = (bottom >>> 16) & 0xff;
                int bottomGreen = (bottom >>> 8) & 0xff;
                int bottomBlue = bottom & 0xff;
                int topRed = (top >>> 16) & 0xff;
                int topGreen = (top >>> 8) & 0xff;
                int topBlue = top & 0xff;
                int blendedRed = blend(bottomRed, topRed, layer.mode);
                int blendedGreen = blend(bottomGreen, topGreen, layer.mode);
                int blendedBlue = blend(bottomBlue, topBlue, layer.mode);
                result[i] = alphaOver(bottom, blendedRed, blendedGreen, blendedBlue, topAlpha);
            }
        }
        return result;
    }

    public int[] generateNormalMap(float strength) {
        int[] flat = flatten();
        float[] heightMap = new float[flat.length];
        for (int i = 0; i < flat.length; i++)
            heightMap[i] = (((flat[i] >>> 16) & 0xff) * 0.299f
                + ((flat[i] >>> 8) & 0xff) * 0.587f
                + (flat[i] & 0xff) * 0.114f) / 255.0f;
        int[] normals = new int[flat.length];
        for (int y = 0; y < this.height; y++) for (int x = 0; x < width; x++) {
            float tl = sample(heightMap, x - 1, y - 1), t = sample(heightMap, x, y - 1), tr = sample(heightMap, x + 1, y - 1);
            float l  = sample(heightMap, x - 1, y),                         r = sample(heightMap, x + 1, y);
            float bl = sample(heightMap, x - 1, y + 1), b = sample(heightMap, x, y + 1), br = sample(heightMap, x + 1, y + 1);
            float gradientX = -tl + tr - 2.0f * l + 2.0f * r - bl + br;
            float gradientY = -tl - 2.0f * t - tr + bl + 2.0f * b + br;
            float nx = -gradientX * strength;
            float ny = -gradientY * strength;
            float nz = 1.0f;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            int red = Math.clamp(Math.round((nx / length * 0.5f + 0.5f) * 255.0f), 0, 255);
            int green = Math.clamp(Math.round((ny / length * 0.5f + 0.5f) * 255.0f), 0, 255);
            int blue = Math.clamp(Math.round((nz / length * 0.5f + 0.5f) * 255.0f), 0, 255);
            normals[y * width + x] = 0xff000000 | red << 16 | green << 8 | blue;
        }
        return normals;
    }

    private float sample(float[] values, int x, int y) {
        return values[Math.floorMod(y, height) * width + Math.floorMod(x, width)];
    }

    private static int blend(int bottom, int top, BlendMode mode) {
        float b = bottom / 255.0f;
        float t = top / 255.0f;
        float result = switch (mode) {
            case NORMAL -> t;
            case MULTIPLY -> b * t;
            case SCREEN -> 1.0f - (1.0f - b) * (1.0f - t);
            case OVERLAY -> b < 0.5f ? 2.0f * b * t : 1.0f - 2.0f * (1.0f - b) * (1.0f - t);
            case ADDITIVE -> Math.min(1.0f, b + t);
        };
        return Math.clamp(Math.round(result * 255.0f), 0, 255);
    }

    private static int alphaOver(int destination, int red, int green, int blue, float sourceAlpha) {
        float destinationAlpha = ((destination >>> 24) & 0xff) / 255.0f;
        float outputAlpha = sourceAlpha + destinationAlpha * (1.0f - sourceAlpha);
        if (outputAlpha <= 0.0001f) return 0;
        int destinationRed = (destination >>> 16) & 0xff;
        int destinationGreen = (destination >>> 8) & 0xff;
        int destinationBlue = destination & 0xff;
        int outRed = Math.round((red * sourceAlpha + destinationRed * destinationAlpha * (1.0f - sourceAlpha)) / outputAlpha);
        int outGreen = Math.round((green * sourceAlpha + destinationGreen * destinationAlpha * (1.0f - sourceAlpha)) / outputAlpha);
        int outBlue = Math.round((blue * sourceAlpha + destinationBlue * destinationAlpha * (1.0f - sourceAlpha)) / outputAlpha);
        return (Math.round(outputAlpha * 255.0f) << 24) | (outRed << 16) | (outGreen << 8) | outBlue;
    }
}
