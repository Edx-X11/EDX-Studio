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
        CliAgentBridge windows = new CliAgentBridge(name -> Optional.empty(), OsPlatform.Family.WINDOWS);
        List<String> command = windows.buildLaunchCommand(CliAgentBridge.CliAgentKind.CLAUDE_CODE, temp, "inspect @crate");
        assertEquals("cmd.exe", command.get(0));
        assertTrue(String.join(" ", command).contains("\"inspect @crate\""));

        CliAgentBridge bareLinux = new CliAgentBridge(name -> Optional.empty(), OsPlatform.Family.LINUX);
        command = bareLinux.buildLaunchCommand(CliAgentBridge.CliAgentKind.CLAUDE_CODE, temp, "inspect @crate");
        assertEquals(List.of("claude", "inspect @crate"), command);
    }

    @Test
    void linuxAndBsdOpenTheFirstDesktopTerminalInTheProjectFolder() {
        CliAgentBridge konsole = new CliAgentBridge(name -> Optional.ofNullable(Map.of(
                "konsole", "/usr/bin/konsole").get(name)), OsPlatform.Family.FREEBSD);
        List<String> command = konsole.buildLaunchCommand(CliAgentBridge.CliAgentKind.GEMINI_CLI, temp, "hi there");
        assertEquals(List.of("/usr/bin/konsole", "--workdir", temp.toAbsolutePath().toString(), "-e",
                "gemini", "-i", "hi there"), command);

        CliAgentBridge gnome = new CliAgentBridge(name -> Optional.ofNullable(Map.of(
                "gnome-terminal", "/usr/bin/gnome-terminal", "xterm", "/usr/bin/xterm").get(name)), OsPlatform.Family.LINUX);
        command = gnome.buildLaunchCommand(CliAgentBridge.CliAgentKind.CODEX_CLI, temp, "");
        assertEquals("/usr/bin/gnome-terminal", command.get(0));
        assertEquals("--working-directory=" + temp.toAbsolutePath(), command.get(1));
        assertEquals(List.of("--", "codex"), command.subList(2, 4));
    }

    @Test
    void macOpensTerminalAppWithSafelyQuotedCommand() {
        Path spaced = temp.resolve("Maddie's Project");
        CliAgentBridge mac = new CliAgentBridge(name -> Optional.empty(), OsPlatform.Family.MACOS);
        List<String> command = mac.buildLaunchCommand(CliAgentBridge.CliAgentKind.CLAUDE_CODE, spaced, "say \"hi\" @file");
        assertEquals("osascript", command.get(0));
        String script = command.get(2);
        assertTrue(script.startsWith("tell application \"Terminal\" to do script \""), script);
        assertTrue(script.contains("Maddie'\\\\''s Project"), script);
        assertTrue(script.contains("'say \\\"hi\\\" @file'"), script);
        assertEquals("'a b'", CliAgentBridge.shellQuote("a b"));
        assertEquals("plain-path/ok", CliAgentBridge.shellQuote("plain-path/ok"));
    }

    @Test
    void windowsArgumentQuotingIsDeterministic() {
        assertEquals(List.of("opencode", "\"hello world\""),
                CliAgentBridge.quoteWindowsArgs(List.of("opencode", "hello world")));
    }
}
