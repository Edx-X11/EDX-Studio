package xyz.etworks.studio.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import static org.junit.jupiter.api.Assertions.*;

class GameExporterTest {
    @TempDir Path temp;

    @Test void standaloneCreatesLaunchersAndPackedCrate() throws Exception {
        Path project = temp.resolve("project");
        Files.createDirectories(project.resolve("scripts"));
        Files.writeString(project.resolve("crate.rbis"), "crate \"demo\" { version: \"0.1.0\" }\n");
        Path out = temp.resolve("game-standalone.zip");
        var report = new GameExporter().export(GameExporter.Target.STANDALONE, project, out, "demo", null, Map.of());
        assertTrue(Files.isRegularFile(out));
        try (ZipFile zip = new ZipFile(out.toFile())) {
            assertNotNull(zip.getEntry("project.rbicrate"));
            assertNotNull(zip.getEntry("run.sh"));
            assertNotNull(zip.getEntry("run.bat"));
            String script = new String(zip.getInputStream(zip.getEntry("run.sh")).readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(script.contains("--game=marshintine"));
            assertTrue(script.contains("--world=save/marshintine.rbicrate"));
            String readme = new String(zip.getInputStream(zip.getEntry("README.txt")).readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(readme.contains("TITLE_SCREEN"));
            assertTrue(readme.contains("Save and quit"));
        }
        assertFalse(report.files().isEmpty());
    }

    @Test void vpmCreatesManifestRuntimeAndDeterministicAssetMeta() throws Exception {
        Path project = temp.resolve("project");
        Files.createDirectories(project.resolve("scripts"));
        Files.writeString(project.resolve("scripts/demo.rbis"), "@server\nfn interact() {}\n");
        Path out = temp.resolve("game.vpm.zip");
        var report = new GameExporter().export(GameExporter.Target.VPM, project, out, "demo", null, Map.of());
        assertTrue(Files.isRegularFile(out));
        assertTrue(report.files().stream().anyMatch(p -> p.endsWith("package.json")));
        try (ZipFile zip = new ZipFile(out.toFile())) {
            assertNotNull(zip.getEntry("com.edx.studio.demo/package.json"));
            assertNotNull(zip.getEntry("com.edx.studio.demo/Runtime/RbiBehaviour0.cs"));
            assertNotNull(zip.getEntry("com.edx.studio.demo/Runtime/RbiBehaviour0.cs.meta"));
        }
        assertTrue(report.diagnostics().stream().anyMatch(s -> s.contains("manual UdonSharp")));
    }

    @Test void steamExportRequiresRealAppId() {
        assertThrows(IllegalArgumentException.class, () ->
            new GameExporter().export(GameExporter.Target.STEAM, temp, temp.resolve("out.zip"), "rbi", "", Map.of()));
    }
}
