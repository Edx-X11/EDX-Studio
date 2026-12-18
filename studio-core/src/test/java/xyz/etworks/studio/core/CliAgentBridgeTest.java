package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class CliAgentBridgeTest {
    @TempDir Path temp;

    @Test
    void detectionUsesInjectedResolverWithoutSpawningProcesses() {
        Map<String, String> installed = Map.of(
                "opencode", "C:/tools/opencode.exe",
                "rb-term", "C:/tools/rb-term.exe");
        CliAgentBridge bridge = new CliAgentBridge(name -> Optional.ofNullable(installed.get(name)));

        var detected = bridge.detectInstalledAgents();

        assertEquals(CliAgentBridge.CliAgentKind.values().length, detected.size());
        CliAgentBridge.DetectedAgent openCode = detected.stream()
                .filter(a -> a.kind() == CliAgentBridge.CliAgentKind.OPENCODE)
                .findFirst().orElseThrow();
        assertTrue(openCode.installed());
        assertEquals("C:/tools/opencode.exe", openCode.resolvedPath());
        CliAgentBridge.DetectedAgent gemini = detected.stream()
                .filter(a -> a.kind() == CliAgentBridge.CliAgentKind.GEMINI_CLI)
                .findFirst().orElseThrow();
        assertFalse(gemini.installed());
        assertEquals("Not found on PATH", gemini.resolvedPath());
    }

    @Test
    void rbTermLaunchCommandKeepsPromptAsOneArgument() {
        CliAgentBridge bridge = new CliAgentBridge(name -> Optional.ofNullable(Map.of(
                "rb-term", "/usr/bin/rb-term", "opencode", "/usr/bin/opencode").get(name)));

        List<String> command = bridge.buildLaunchCommand(
                CliAgentBridge.CliAgentKind.OPENCODE, temp, "Fix @file diagnostics");

        assertEquals(List.of(
                "/usr/bin/rb-term", "--working-directory", temp.toAbsolutePath().toString(),
                "-e", "opencode", "--prompt", "Fix @file diagnostics"), command);
    }

    @Test
    void fallbackCommandDoesNotRequireRbTerm() {
        CliAgentBridge bridge = new CliAgentBridge(name -> Optional.empty());
        List<String> command = bridge.buildLaunchCommand(
                CliAgentBridge.CliAgentKind.CLAUDE_CODE, temp, "inspect @crate");

        if (CliAgentBridge.isWindows()) {
            assertEquals("cmd.exe", command.get(0));
            assertTrue(String.join(" ", command).contains("\"inspect @crate\""));
        } else {
            assertEquals("claude", command.get(0));
            assertEquals("inspect @crate", command.get(1));
        }
    }

    @Test
    void windowsArgumentQuotingIsDeterministic() {
        assertEquals(List.of("opencode", "\"hello world\""),
                CliAgentBridge.quoteWindowsArgs(List.of("opencode", "hello world")));
    }
}
