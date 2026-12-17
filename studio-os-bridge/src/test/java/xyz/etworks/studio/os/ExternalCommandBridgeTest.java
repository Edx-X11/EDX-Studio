package xyz.etworks.studio.os;

import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ExternalCommandBridgeTest {
    @Test
    void detectsShellAndRunsSimpleCommand() throws Exception {
        var bridge = new ExternalCommandBridge();
        if (!bridge.isExecutableAvailable("java")) return;
        var result = bridge.run(List.of("java", "-version"), Duration.ofSeconds(10));
        assertTrue(result.exitCode() == 0);
    }
}
