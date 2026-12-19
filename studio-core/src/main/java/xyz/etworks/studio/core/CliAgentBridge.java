package xyz.etworks.studio.core;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Headless-safe bridge for launching terminal coding agents from RB-Term.
 *
 * <p>PATH discovery is a pure filesystem scan: it uses neither {@code where}/{@code which}
 * subprocesses nor the network, so detection is deterministic in CI. External processes are
 * only started when {@link #launchAgent} is explicitly called from the UI.</p>
 */
public final class CliAgentBridge {

    public enum CliAgentKind {
        OPENCODE("OpenCode", "opencode", "--prompt"),
        GEMINI_CLI("Gemini CLI", "gemini", "-i"),
        CLAUDE_CODE("Claude Code", "claude", ""),
        CODEX_CLI("Codex CLI", "codex", "");

        public final String displayName;
        public final String executable;
        public final String promptFlag;

        CliAgentKind(String displayName, String executable, String promptFlag) {
            this.displayName = displayName;
            this.executable = executable;
            this.promptFlag = promptFlag;
        }
    }

    public record DetectedAgent(CliAgentKind kind, boolean installed, String resolvedPath) {}

    private static final String NOT_FOUND = "Not found on PATH";
    private static final String RB_TERM = "rb-term";

    private final Function<String, Optional<String>> resolver;
    private final OsPlatform.Family family;

    public CliAgentBridge() {
        this(CliAgentBridge::findExecutableOnPath);
    }

    /** Injection point for deterministic tests; no external command is ever spawned here. */
    public CliAgentBridge(Function<String, Optional<String>> resolver) {
        this(resolver, OsPlatform.current().family());
    }

    /** Fully injected variant so every platform's terminal command can be tested anywhere. */
    public CliAgentBridge(Function<String, Optional<String>> resolver, OsPlatform.Family family) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.family = Objects.requireNonNull(family, "family");
    }

    public List<DetectedAgent> detectInstalledAgents() {
        List<DetectedAgent> detected = new ArrayList<>();
        for (CliAgentKind kind : CliAgentKind.values()) {
            Optional<String> path = resolver.apply(kind.executable);
            detected.add(new DetectedAgent(kind, path.isPresent(), path.orElse(NOT_FOUND)));
        }
        return List.copyOf(detected);
    }

    /**
     * Builds a cross-platform command without starting it. Terminal agents need a real
     * terminal window, so the command opens one: RB-Term when installed, otherwise a new
     * console on Windows, Terminal.app on macOS, or the first desktop terminal found on
     * Linux/BSD. Only when no terminal exists is the agent started directly.
     */
    public List<String> buildLaunchCommand(CliAgentKind kind, Path projectDir, String initialPrompt) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(projectDir, "projectDir");
        String dir = projectDir.toAbsolutePath().toString();

        List<String> agentArgs = new ArrayList<>();
        agentArgs.add(kind.executable);
        if (initialPrompt != null && !initialPrompt.isBlank()) {
            if (!kind.promptFlag.isEmpty()) agentArgs.add(kind.promptFlag);
            agentArgs.add(initialPrompt);
        }

        Optional<String> rbTerm = resolver.apply(RB_TERM);
        if (rbTerm.isPresent()) {
            List<String> command = new ArrayList<>();
            command.add(rbTerm.get());
            command.add("--working-directory");
            command.add(dir);
            command.add("-e");
            command.addAll(agentArgs);
            return List.copyOf(command);
        }

        if (family == OsPlatform.Family.WINDOWS) {
            List<String> command = new ArrayList<>();
            command.add("cmd.exe");
            command.add("/c");
            command.add("start");
            command.add("EDX-Studio Agent — " + kind.displayName);
            command.add("cmd.exe");
            command.add("/k");
            command.add(String.join(" ", quoteWindowsArgs(agentArgs)));
            return List.copyOf(command);
        }
        if (family == OsPlatform.Family.MACOS) {
            String shellLine = "cd " + shellQuote(dir) + " && " + String.join(" ", agentArgs.stream().map(CliAgentBridge::shellQuote).toList());
            return List.of("osascript",
                "-e", "tell application \"Terminal\" to do script \"" + appleScriptEscape(shellLine) + "\"",
                "-e", "tell application \"Terminal\" to activate");
        }
        for (TerminalEmulator terminal : TerminalEmulator.values()) {
            Optional<String> found = resolver.apply(terminal.executable);
            if (found.isEmpty()) continue;
            List<String> command = new ArrayList<>();
            command.add(found.get());
            command.addAll(terminal.directoryArgs(dir));
            command.addAll(terminal.execPrefix);
            command.addAll(agentArgs);
            return List.copyOf(command);
        }
        return List.copyOf(agentArgs);
    }

    /** Desktop terminals probed in order on Linux and BSD. */
    enum TerminalEmulator {
        X_TERMINAL_EMULATOR("x-terminal-emulator", List.of("-e")),
        KGX("kgx", List.of("--")),
        GNOME_TERMINAL("gnome-terminal", List.of("--")),
        KONSOLE("konsole", List.of("-e")),
        XFCE4_TERMINAL("xfce4-terminal", List.of("-x")),
        ALACRITTY("alacritty", List.of("-e")),
        KITTY("kitty", List.of()),
        FOOT("foot", List.of()),
        WEZTERM("wezterm", List.of("--")),
        XTERM("xterm", List.of("-e"));

        final String executable;
        final List<String> execPrefix;

        TerminalEmulator(String executable, List<String> execPrefix) {
            this.executable = executable;
            this.execPrefix = execPrefix;
        }

        List<String> directoryArgs(String dir) {
            return switch (this) {
                case KGX, GNOME_TERMINAL, XFCE4_TERMINAL, FOOT -> List.of("--working-directory=" + dir);
                case KONSOLE -> List.of("--workdir", dir);
                case ALACRITTY -> List.of("--working-directory", dir);
                case KITTY -> List.of("--directory", dir);
                case WEZTERM -> List.of("start", "--cwd", dir);
                default -> List.of();
            };
        }
    }

    /** POSIX single-quote quoting; safe for any byte sequence except NUL. */
    public static String shellQuote(String value) {
        if (value.matches("[A-Za-z0-9_./:@%+=,-]+")) return value;
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String appleScriptEscape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** Only called from an explicit UI action. */
    public Process launchAgent(CliAgentKind kind, Path projectDir, String initialPrompt) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(buildLaunchCommand(kind, projectDir, initialPrompt));
        builder.directory(projectDir.toFile());
        return builder.start();
    }

    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /**
     * Pure filesystem probe (PATH, PATHEXT and well-known install folders such as Homebrew or
     * npm's global bin); returns an absolute path when found.
     */
    public static Optional<String> findExecutableOnPath(String binaryName) {
        return new ExecutableLocator().find(binaryName).map(Path::toString);
    }

    /** Quotes each argument for cmd.exe; multi-word prompts stay a single argument. */
    public static List<String> quoteWindowsArgs(List<String> args) {
        List<String> quoted = new ArrayList<>(args.size());
        for (String arg : args) {
            if (arg.matches("[A-Za-z0-9_./:\\-]+")) {
                quoted.add(arg);
            } else {
                quoted.add("\"" + arg.replace("\"", "\"\"") + "\"");
            }
        }
        return List.copyOf(quoted);
    }
}
