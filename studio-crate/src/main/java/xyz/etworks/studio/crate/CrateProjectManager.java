package xyz.etworks.studio.crate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class CrateProjectManager {
    public static final String MANIFEST_ENTRY = "manifest.sha256";

    public record VerificationResult(boolean valid, int verifiedFiles, List<String> failures) {}
    public record CrateManifest(String name, String version, String license, String profile) {}

    public void packCrate(Path sourceDir, Path crateFile) throws IOException {
        if (!Files.isDirectory(sourceDir)) throw new IllegalArgumentException("Source project directory does not exist");
        if (crateFile.getParent() != null) Files.createDirectories(crateFile.getParent());
        Map<String, String> hashes = new TreeMap<>();
        List<Path> files;
        try (var stream = Files.walk(sourceDir)) {
            files = stream.filter(Files::isRegularFile).sorted().toList();
        }
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(crateFile,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            for (Path file : files) {
                String name = sourceDir.relativize(file).toString().replace('\\', '/');
                if (MANIFEST_ENTRY.equals(name)) continue;
                byte[] bytes = Files.readAllBytes(file);
                hashes.put(name, sha256Hex(bytes));
                zip.putNextEntry(new ZipEntry(name));
                zip.write(bytes);
                zip.closeEntry();
            }
            StringBuilder manifest = new StringBuilder();
            for (var entry : hashes.entrySet())
                manifest.append(entry.getValue()).append("  ").append(entry.getKey()).append('\n');
            zip.putNextEntry(new ZipEntry(MANIFEST_ENTRY));
            zip.write(manifest.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    public VerificationResult unpackCrate(Path crateFile, Path targetDir) throws IOException {
        Map<String, String> expected = new LinkedHashMap<>();
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(crateFile))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                byte[] data = zip.readAllBytes();
                if (MANIFEST_ENTRY.equals(entry.getName()))
                    parseManifest(new String(data, StandardCharsets.UTF_8), expected);
                else
                    entries.put(entry.getName(), data);
                zip.closeEntry();
            }
        }
        if (expected.isEmpty()) return new VerificationResult(false, 0, List.of("Missing or empty manifest.sha256"));
        List<String> failures = new ArrayList<>();
        int verified = 0;
        for (var item : expected.entrySet()) {
            byte[] data = entries.get(item.getKey());
            if (data == null) failures.add("MISSING: " + item.getKey());
            else if (!item.getValue().equalsIgnoreCase(sha256Hex(data))) failures.add("HASH_MISMATCH: " + item.getKey());
            else verified++;
        }
        if (!failures.isEmpty()) return new VerificationResult(false, verified, List.copyOf(failures));

        for (String entryName : entries.keySet()) {
            if (!expected.containsKey(entryName))
                failures.add("UNLISTED: " + entryName);
        }
        if (!failures.isEmpty()) return new VerificationResult(false, verified, List.copyOf(failures));

        Path root = targetDir.toAbsolutePath().normalize();
        Files.createDirectories(root);
        for (var item : entries.entrySet()) {
            Path destination = root.resolve(item.getKey()).normalize();
            if (!destination.startsWith(root)) throw new SecurityException("Blocked Zip-Slip path traversal");
            if (destination.getParent() != null) Files.createDirectories(destination.getParent());
            Files.write(destination, item.getValue());
        }
        return new VerificationResult(true, verified, List.of());
    }

    public CrateManifest readManifest(Path sourceDir) throws IOException {
        Path crate = sourceDir.resolve("crate.rbis");
        if (!Files.isRegularFile(crate)) throw new IllegalArgumentException("crate.rbis not found");
        String text = Files.readString(crate, StandardCharsets.UTF_8);
        return new CrateManifest(
            regex(text, "name", "untitled"),
            regex(text, "version", "0.1.0"),
            regex(text, "license", "MIT"),
            regex(text, "profile", ":code_only")
        );
    }

    private static String regex(String text, String key, String fallback) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
            .compile("\\b" + key + "\\s*:\\s*([:\"']?[A-Za-z0-9_.:-]+)").matcher(text);
        if (!matcher.find()) return fallback;
        return matcher.group(1).replace("\"", "").replace("'", "").replace(":", "");
    }

    private static void parseManifest(String text, Map<String, String> output) {
        for (String line : text.split("\\R")) {
            int separator = line.indexOf("  ");
            if (separator > 0) output.put(line.substring(separator + 2).trim(), line.substring(0, separator).trim());
        }
    }

    public static String sha256Hex(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) hex.append(String.format(Locale.ROOT, "%02x", value));
            return hex.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
