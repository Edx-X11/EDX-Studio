package xyz.etworks.studio.viewport;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

/**
 * Clean-room HDRI (.hdr RGBE) and standard image (.png/.jpg) equirectangular skybox/cubemap loader.
 */
public final class HdriLoader {
    public record EnvironmentMap(int width, int height, float[] rgbPixels, String sourceName) {
        public EnvironmentMap {
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("HDRI dimensions must be positive");
            rgbPixels = rgbPixels.clone();
            if (rgbPixels.length != Math.multiplyExact(Math.multiplyExact(width, height), 3)) {
                throw new IllegalArgumentException("RGB pixel buffer size mismatch");
            }
            sourceName = Objects.requireNonNullElse(sourceName, "environment");
        }

        @Override public float[] rgbPixels() { return rgbPixels.clone(); }

        /** Samples the equirectangular map along a world-space direction vector. */
        public float[] sampleDirection(float dx, float dy, float dz, float rotationDegrees, float exposure) {
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6f) len = 1f;
            float nx = dx / len, ny = Math.clamp(dy / len, -1f, 1f), nz = dz / len;
            double rot = Math.toRadians(rotationDegrees);
            double rx = nx * Math.cos(rot) - nz * Math.sin(rot);
            double rz = nx * Math.sin(rot) + nz * Math.cos(rot);
            double u = 0.5 + Math.atan2(rz, rx) / (2.0 * Math.PI);
            double v = 0.5 - Math.asin(ny) / Math.PI;
            int px = Math.floorMod((int) Math.floor(u * width), width);
            int py = Math.clamp((int) Math.floor(v * height), 0, height - 1);
            int idx = (py * width + px) * 3;
            return new float[]{
                rgbPixels[idx] * exposure,
                rgbPixels[idx + 1] * exposure,
                rgbPixels[idx + 2] * exposure
            };
        }
    }

    public EnvironmentMap load(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        if (!Files.isRegularFile(path)) throw new IOException("Environment map does not exist: " + path);
        String name = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".hdr")) {
            try (InputStream in = new BufferedInputStream(Files.newInputStream(path))) {
                return readRadianceHdr(in, path.getFileName().toString());
            }
        }
        BufferedImage img = ImageIO.read(path.toFile());
        if (img == null) throw new IOException("Unsupported skybox/HDRI image format: " + path.getFileName());
        int w = img.getWidth(), h = img.getHeight();
        float[] rgb = new float[w * h * 3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                int idx = (y * w + x) * 3;
                rgb[idx] = (float) Math.pow(((argb >>> 16) & 0xFF) / 255.0, 2.2);
                rgb[idx + 1] = (float) Math.pow(((argb >>> 8) & 0xFF) / 255.0, 2.2);
                rgb[idx + 2] = (float) Math.pow((argb & 0xFF) / 255.0, 2.2);
            }
        }
        return new EnvironmentMap(w, h, rgb, path.getFileName().toString());
    }

    private static EnvironmentMap readRadianceHdr(InputStream in, String name) throws IOException {
        String headerLine = readAsciiLine(in);
        if (!headerLine.startsWith("#?RADIANCE") && !headerLine.startsWith("#?RGBE")) {
            throw new IOException("Not a valid Radiance .hdr header");
        }
        String line;
        while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
            // Skip metadata lines until blank line before resolution string
        }
        String res = readAsciiLine(in);
        if (res == null) throw new EOFException("Missing .hdr resolution line");
        String[] parts = res.trim().split("\\s+");
        if (parts.length != 4 || !parts[0].equals("-Y") || !parts[2].equals("+X")) {
            throw new IOException("Unsupported .hdr orientation: " + res);
        }
        int height = Integer.parseInt(parts[1]);
        int width = Integer.parseInt(parts[3]);
        if (width <= 0 || height <= 0 || width > 16384 || height > 16384) {
            throw new IOException("HDRI dimensions out of bounds: " + width + "x" + height);
        }

        float[] rgb = new float[Math.multiplyExact(Math.multiplyExact(width, height), 3)];
        byte[] scanline = new byte[width * 4];
        for (int y = 0; y < height; y++) {
            int b0 = in.read();
            int b1 = in.read();
            int b2 = in.read();
            int b3 = in.read();
            if (b3 < 0) throw new EOFException("Truncated HDR scanline");

            if (b0 == 2 && b1 == 2 && ((b2 << 8) | b3) == width && width >= 8 && width <= 0x7FFF) {
                for (int channel = 0; channel < 4; channel++) {
                    int pos = 0;
                    while (pos < width) {
                        int count = in.read();
                        if (count < 0) throw new EOFException("Truncated HDR RLE run");
                        if (count > 128) {
                            int run = count - 128;
                            int val = in.read();
                            if (val < 0 || pos + run > width) throw new IOException("Corrupt HDR RLE run");
                            for (int i = 0; i < run; i++) scanline[pos++ * 4 + channel] = (byte) val;
                        } else {
                            if (count == 0 || pos + count > width) throw new IOException("Corrupt HDR literal run");
                            for (int i = 0; i < count; i++) {
                                int val = in.read();
                                if (val < 0) throw new EOFException("Truncated HDR literal data");
                                scanline[pos++ * 4 + channel] = (byte) val;
                            }
                        }
                    }
                }
            } else {
                scanline[0] = (byte) b0;
                scanline[1] = (byte) b1;
                scanline[2] = (byte) b2;
                scanline[3] = (byte) b3;
                int remaining = width * 4 - 4;
                byte[] rest = in.readNBytes(remaining);
                if (rest.length != remaining) throw new EOFException("Truncated uncompressed HDR scanline");
                System.arraycopy(rest, 0, scanline, 4, remaining);
            }

            for (int x = 0; x < width; x++) {
                int s = x * 4;
                int exp = scanline[s + 3] & 0xFF;
                int idx = (y * width + x) * 3;
                if (exp == 0) {
                    Arrays.fill(rgb, idx, idx + 3, 0f);
                } else {
                    float scale = (float) Math.scalb(1.0, exp - (128 + 8));
                    rgb[idx] = ((scanline[s] & 0xFF) + 0.5f) * scale;
                    rgb[idx + 1] = ((scanline[s + 1] & 0xFF) + 0.5f) * scale;
                    rgb[idx + 2] = ((scanline[s + 2] & 0xFF) + 0.5f) * scale;
                }
            }
        }
        return new EnvironmentMap(width, height, rgb, name);
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        if (b == -1 && buf.size() == 0) return null;
        return buf.toString(StandardCharsets.US_ASCII);
    }
}
