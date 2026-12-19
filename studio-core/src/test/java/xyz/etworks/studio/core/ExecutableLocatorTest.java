package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ExecutableLocatorTest {
    @TempDir Path temp;

    private Path executable(Path dir, String name) throws Exception {
        Files.createDirectories(dir);
        Path file = dir.resolve(name);
        Files.writeString(file, "#!/bin/sh\nexit 0\n");
        file.toFile().setExecutable(true);
        return file;
    }

    @Test void findsToolsOnPathAndSkipsMalformedEntries() throws Exception {
        Path bin = temp.resolve("tools bin");
        Path rbis = executable(bin, "rbis");
        // Uses the host's own PATH separator: Windows drive letters contain ':'.
        OsPlatform host = OsPlatform.current();
        String sep = host.isWindows() ? ";" : ":";
        String path = "\u0000bad" + sep + "   " + sep + bin;
        var locator = new ExecutableLocator(host, Map.of("PATH", path), temp.resolve("home").toString());
        assertEquals(rbis.toAbsolutePath().normalize(), locator.find("rbis").orElseThrow());
        assertTrue(locator.find("definitely-not-installed-edx").isEmpty());
        assertTrue(locator.find("").isEmpty());
        assertTrue(locator.find(null).isEmpty());
    }

    @Test void windowsUsesPathextAndQuotedPathEntries() throws Exception {
        Path bin = temp.resolve("Program Files").resolve("RBIScript");
        Path rbis = executable(bin, "rbis.exe");
        OsPlatform windows = OsPlatform.detect("Windows 11", "amd64", Map.of());
        var locator = new ExecutableLocator(windows,
            Map.of("Path", "\"" + bin + "\";C:\\missing", "PATHEXT", ".COM;.EXE;.BAT;.CMD"), temp.toString());
        assertEquals(rbis.toAbsolutePath().normalize(), locator.find("rbis").orElseThrow());
        assertEquals(rbis.toAbsolutePath().normalize(), locator.find("rbis.exe").orElseThrow());
    }

    @Test void searchesHomeLocalBinEvenWhenPathIsMinimal() throws Exception {
        Path home = temp.resolve("home");
        Path tool = executable(home.resolve(".local").resolve("bin"), "claude");
        OsPlatform mac = OsPlatform.detect("Mac OS X", "aarch64", Map.of());
        var locator = new ExecutableLocator(mac, Map.of("PATH", "/usr/bin:/bin"), home.toString());
        assertEquals(tool.toAbsolutePath().normalize(), locator.find("claude").orElseThrow());
        assertTrue(locator.searchDirectories().contains(Path.of("/opt/homebrew/bin")));
    }

    @Test void overrideVariableWinsAndMustPointAtARealFile() throws Exception {
        Path custom = executable(temp.resolve("custom"), "my-rbis");
        OsPlatform linux = OsPlatform.detect("Linux", "amd64", Map.of());
        var locator = new ExecutableLocator(linux, Map.of("PATH", "", "EDX_RBISCRIPT", custom.toString()), temp.toString());
        assertEquals(custom.toAbsolutePath().normalize(), locator.find("rbis", "EDX_RBISCRIPT").orElseThrow());
        var missing = new ExecutableLocator(linux, Map.of("EDX_RBISCRIPT", temp.resolve("nope").toString()), temp.toString());
        assertTrue(missing.find("rbis", "EDX_RBISCRIPT").isEmpty());
    }

    @Test void absolutePathsAreCheckedDirectly() throws Exception {
        Path tool = executable(temp.resolve("direct"), "tool");
        var locator = new ExecutableLocator(OsPlatform.detect("Linux", "amd64", Map.of()), Map.of(), temp.toString());
        assertTrue(locator.isAvailable(tool.toString()));
        assertFalse(locator.isAvailable(temp.resolve("direct").resolve("missing").toString()));
    }
}
