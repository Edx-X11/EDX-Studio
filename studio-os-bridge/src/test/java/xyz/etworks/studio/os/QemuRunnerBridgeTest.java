package xyz.etworks.studio.os;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class QemuRunnerBridgeTest {
    @Test void commandUsesConfiguredIsoSerialStdioAndMonitor() throws Exception {
        Path executable = Path.of("qemu-system-x86_64");
        Path iso = Files.createTempFile("rbi-kernel", ".iso");
        try {
            List<String> command = QemuRunnerBridge.buildCommand(executable, iso, 34567, 1024);
            assertEquals(executable.toString(), command.getFirst());
            assertTrue(command.contains("-serial"));
            assertEquals("stdio", command.get(command.indexOf("-serial") + 1));
            assertEquals(iso.toAbsolutePath().toString(), command.get(command.indexOf("-cdrom") + 1));
            assertTrue(command.stream().anyMatch(arg -> arg.startsWith("tcp:127.0.0.1:34567")));
        } finally { Files.deleteIfExists(iso); }
    }

    @Test void missingBinaryProducesInstallationDiagnosticWithoutStartingAProcess() {
        var bridge = new QemuRunnerBridge(Map.of("PATH", "", "HOME", "/nonexistent-edx-home"), "Linux");
        org.junit.jupiter.api.Assumptions.assumeFalse(bridge.availability().available(),
            "QEMU is installed system-wide on this runner");
        assertTrue(bridge.diagnostic().contains("qemu-system-x86_64"));
        var result = bridge.start(Path.of("not-installed.iso"));
        assertFalse(result.started());
        assertTrue(result.diagnostic().contains("Install QEMU"));
        assertTrue(result.diagnostic().contains("EDX_QEMU"));
        bridge.close();
    }

    @Test void invalidCommandOptionsFailBeforeAnyProcessLaunch() {
        assertThrows(IllegalArgumentException.class,
            () -> QemuRunnerBridge.buildCommand(Path.of("qemu"), Path.of("kernel.iso"), 0, 512));
        assertThrows(IllegalArgumentException.class,
            () -> QemuRunnerBridge.buildCommand(Path.of("qemu"), Path.of("kernel.iso"), 1234, 32));
    }
}
