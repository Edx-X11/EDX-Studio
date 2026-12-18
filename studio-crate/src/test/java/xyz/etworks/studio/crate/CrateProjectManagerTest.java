package xyz.etworks.studio.crate;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class CrateProjectManagerTest {
    @Test
    void packsVerifiesAndExtractsCrate(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        Path source = temp.resolve("project");
        Files.createDirectories(source);
        Files.writeString(source.resolve("crate.rbis"), "crate test { version: \"0.1.0\", license: \"MIT\", profile: :code_only }");
        Path crate = temp.resolve("test.rbicrate");
        CrateProjectManager manager = new CrateProjectManager();
        manager.packCrate(source, crate);
        var result = manager.unpackCrate(crate, temp.resolve("unpacked"));
        assertTrue(result.valid());
        assertTrue(result.verifiedFiles() >= 1);
        assertTrue(Files.isRegularFile(temp.resolve("unpacked/crate.rbis")));
        assertEquals("0.1.0", manager.readManifest(temp.resolve("unpacked")).version());
    }

    @Test
    void reportsMissingManifest(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        Path crate = temp.resolve("bad.rbicrate");
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(crate))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("a.txt"));
            zip.write("data".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        var result = new CrateProjectManager().unpackCrate(crate, temp.resolve("out"));
        assertFalse(result.valid());
        assertTrue(result.failures().get(0).contains("manifest"));
    }

    @Test
    void rejectsPathTraversalBeforeWritingFiles(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        Path crate = temp.resolve("malicious.rbicrate");
        byte[] content = "outside".getBytes(StandardCharsets.UTF_8);
        String hash = CrateProjectManager.sha256Hex(content);
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(crate))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("../escape.txt"));
            zip.write(content);
            zip.closeEntry();
            zip.putNextEntry(new java.util.zip.ZipEntry(CrateProjectManager.MANIFEST_ENTRY));
            zip.write((hash + "  ../escape.txt\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        Path output = temp.resolve("out");
        assertThrows(SecurityException.class,
            () -> new CrateProjectManager().unpackCrate(crate, output));
        assertFalse(Files.exists(temp.resolve("escape.txt")));
        assertFalse(Files.exists(output));
    }

    @Test
    void rejectsExistingDestinationSymlink(@org.junit.jupiter.api.io.TempDir Path temp) throws Exception {
        Path crate = temp.resolve("symlink.rbicrate");
        byte[] content = "replace".getBytes(StandardCharsets.UTF_8);
        String hash = CrateProjectManager.sha256Hex(content);
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(crate))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("escape.txt"));
            zip.write(content);
            zip.closeEntry();
            zip.putNextEntry(new java.util.zip.ZipEntry(CrateProjectManager.MANIFEST_ENTRY));
            zip.write((hash + "  escape.txt\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        Path output = temp.resolve("out");
        Files.createDirectories(output);
        Path outside = temp.resolve("outside.txt");
        Files.writeString(outside, "safe");
        try {
            Files.createSymbolicLink(output.resolve("escape.txt"), outside);
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException exception) {
            return;
        }

        assertThrows(SecurityException.class,
            () -> new CrateProjectManager().unpackCrate(crate, output));
        assertEquals("safe", Files.readString(outside));
    }
}
