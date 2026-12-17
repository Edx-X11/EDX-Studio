package xyz.etworks.studio.os;

import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExternalCommandBridgeTest {
    @Test
    void detectsShellAndRunsSimpleCommand() throws Exception {
        var bridge = new ExternalCommandBridge();
        assertTrue(bridge.isExecutableAvailable("java"));
        var result = bridge.run(List.of("java", "-version"), Duration.ofSeconds(10));
        assertEquals(0, result.exitCode());
    }

    @Test
    void requiresPositiveTimeout() {
        var bridge = new ExternalCommandBridge();
        assertThrows(IllegalArgumentException.class,
            () -> bridge.run(List.of("java"), Duration.ZERO));
    }

    @Test
    void exposesCleanExternalToolNames() {
        assertEquals("RB-Files", ExternalCommandBridge.ExternalTool.RB_FILES.executableName());
        assertEquals("RB-Term", ExternalCommandBridge.ExternalTool.RB_TERM.executableName());
        assertEquals("qemu", ExternalCommandBridge.ExternalTool.QEMU.executableName());
    }

    @Test
    void detectsAbsoluteExecutableOverride(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp)
            throws Exception {
        java.nio.file.Path executable = temp.resolve("tool");
        java.nio.file.Files.writeString(executable, "#!/bin/sh\n");
        executable.toFile().setExecutable(true);
        var bridge = new ExternalCommandBridge();
        assertTrue(bridge.isExecutableAvailable(executable.toAbsolutePath().toString()));
    }
}
