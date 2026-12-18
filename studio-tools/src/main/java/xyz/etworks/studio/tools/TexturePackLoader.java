package xyz.etworks.studio.tools;

import xyz.etworks.studio.crate.CrateProjectManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Loads .rbicrate and .zip texture packs strictly gated by a root rbitex.json manifest
 * with `"format": "0.1"`.
 */
public final class TexturePackLoader {
    public static final String MANIFEST_NAME = "rbitex.json";
    public static final String REQUIRED_FORMAT = "0.1";

    public record TextureEntry(String path, int width, int height, int[] pixels) {
        public TextureEntry { pixels = pixels.clone(); }
        @Override public int[] pixels() { return pixels.clone(); }
    }

    public record LoadedPack(String name, String format, String description, Map<String, TextureEntry> textures) {
        public LoadedPack { textures = Map.copyOf(textures); }
    }

    private static final Pattern FORMAT_PATTERN = Pattern.compile("\"format\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern NAME_PATTERN = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern DESC_PATTERN = Pattern.compile("\"description\"\\s*:\\s*\"([^\"]+)\"");

    public LoadedPack load(Path packFile) throws IOException {
        Objects.requireNonNull(packFile, "packFile");
        if (!Files.isRegularFile(packFile)) throw new IOException("Texture pack does not exist: " + packFile);
        String fileName = packFile.getFileName().toString().toLowerCase(Locale.ROOT);
        Map<String, byte[]> files = new LinkedHashMap<>();

        if (fileName.endsWith(".rbicrate")) {
            Path temp = Files.createTempDirectory("edx-texpack-");
            try {
                var result = new CrateProjectManager().unpackCrate(packFile, temp);
                if (!result.valid()) {
                    throw new IOException("Invalid .rbicrate texture pack: " + String.join(", ", result.failures()));
                }
                try (var walk = Files.walk(temp)) {
                    for (Path p : walk.filter(Files::isRegularFile).sorted().toList()) {
                        String rel = temp.relativize(p).toString().replace('\\', '/');
                        files.put(rel, Files.readAllBytes(p));
                    }
                }
            } finally {
                deleteQuietly(temp);
            }
        } else if (fileName.endsWith(".zip")) {
            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(packFile))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    String safe = safeName(entry.getName(), entry.isDirectory());
                    if (!entry.isDirectory()) {
                        files.put(safe, zip.readAllBytes());
                    }
                    zip.closeEntry();
                }
            }
        } else {
            throw new IOException("Unsupported texture pack extension (expected .rbicrate or .zip): " + fileName);
        }

        byte[] manifestBytes = files.get(MANIFEST_NAME);
        if (manifestBytes == null) {
            throw new IOException("Texture pack rejected: missing root " + MANIFEST_NAME);
        }
        String manifest = new String(manifestBytes, StandardCharsets.UTF_8);
        String format = match(FORMAT_PATTERN, manifest, "");
        if (!REQUIRED_FORMAT.equals(format)) {
            throw new IOException("Texture pack rejected: rbitex.json must declare \"format\": \"" + REQUIRED_FORMAT + "\" (found \"" + format + "\")");
        }
        String name = match(NAME_PATTERN, manifest, packFile.getFileName().toString());
        String description = match(DESC_PATTERN, manifest, "");

        Map<String, TextureEntry> textures = new TreeMap<>();
        for (var entry : files.entrySet()) {
            if (!entry.getKey().toLowerCase(Locale.ROOT).endsWith(".png")) continue;
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(entry.getValue()));
            if (image == null) throw new IOException("Invalid PNG texture in pack: " + entry.getKey());
            int w = image.getWidth(), h = image.getHeight();
            int[] pixels = image.getRGB(0, 0, w, h, null, 0, w);
            textures.put(entry.getKey(), new TextureEntry(entry.getKey(), w, h, pixels));
        }
        return new LoadedPack(name, format, description, textures);
    }

    private static String match(Pattern pattern, String text, String fallback) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : fallback;
    }

    private static String safeName(String raw, boolean dir) {
        if (raw == null || raw.isBlank() || raw.indexOf('\\') >= 0) {
            throw new SecurityException("Invalid archive entry path");
        }
        String clean = dir && raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
        if (clean.isBlank() || clean.startsWith("/") || clean.matches("^[A-Za-z]:.*")) {
            throw new SecurityException("Invalid archive entry path: " + raw);
        }
        for (String seg : clean.split("/", -1)) {
            if (seg.isBlank() || seg.equals(".") || seg.equals("..")) {
                throw new SecurityException("Blocked Zip-Slip path traversal: " + raw);
            }
        }
        return clean;
    }

    private static void deleteQuietly(Path dir) {
        try (var s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }
}
