package xyz.etworks.studio.crate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CratePackInsideProjectTest {
    @TempDir Path temp;

    @Test void packingIntoTheProjectFolderNeverIncludesTheCrateItself() throws Exception {
        Path project = Files.createDirectories(temp.resolve("My Project"));
        Files.writeString(project.resolve("main.rbis"), "fn main() {}\n");
        Path crate = project.resolve("My Project.rbicrate");
        CrateProjectManager manager = new CrateProjectManager();
        manager.packCrate(project, crate);
        manager.packCrate(project, crate); // the second pack sees the first crate in the folder

        Path out = temp.resolve("out");
        var result = manager.unpackCrate(crate, out);
        assertTrue(result.valid(), String.valueOf(result.failures()));
        assertEquals(1, result.verifiedFiles());
        assertFalse(Files.exists(out.resolve("My Project.rbicrate")));
        assertFalse(Files.exists(project.resolve("My Project.rbicrate.part")), "no temporary file left behind");
    }
}
