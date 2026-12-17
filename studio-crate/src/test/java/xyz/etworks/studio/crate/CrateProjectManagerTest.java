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
}
