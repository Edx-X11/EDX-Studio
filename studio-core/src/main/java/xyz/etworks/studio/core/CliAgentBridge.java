package xyz.etworks.studio.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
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

    public CliAgentBridge() {
        this(CliAgentBridge::findExecutableOnPath);
    }

    /** Injection point for deterministic tests; no external command is ever spawned here. */
    public CliAgentBridge(Function<String, Optional<String>> resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    public List<DetectedAgent> detectInstalledAgents() {
        List<DetectedAgent> detected = new ArrayList<>();
        for (CliAgentKind kind : CliAgentKind.values()) {
            Optional<String> path = resolver.apply(kind.executable);
            detected.add(new DetectedAgent(kind, path.isPresent(), path.orElse(NOT_FOUND)));
        }
        return List.copyOf(detected);
    }

    /** Builds a cross-platform command without starting it. */
    public List<String> buildLaunchCommand(CliAgentKind kind, Path projectDir, String initialPrompt) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(projectDir, "projectDir");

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
            command.add(projectDir.toAbsolutePath().toString());
            command.add("-e");
            command.addAll(agentArgs);
            return List.copyOf(command);
        }

        if (isWindows()) {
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
        return List.copyOf(agentArgs);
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

    /** Pure PATH probe with Windows PATHEXT handling; returns an absolute path when found. */
    public static Optional<String> findExecutableOnPath(String binaryName) {
        if (binaryName == null || binaryName.isBlank()) return Optional.empty();
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) return Optional.empty();

        List<String> names = new ArrayList<>();
        names.add(binaryName);
        if (isWindows()) {
            String ext = System.getenv("PATHEXT");
            String[] extensions = ext == null || ext.isBlank()
                    ? new String[]{".COM", ".EXE", ".BAT", ".CMD"}
                    : ext.split(File.pathSeparator);
            for (String candidate : extensions) {
                String trimmed = candidate.trim();
                if (!trimmed.isEmpty() && !names.contains(binaryName + trimmed.toLowerCase(Locale.ROOT))) {
                    names.add(binaryName + trimmed.toLowerCase(Locale.ROOT));
                }
            }
        }

        for (String entry : pathEnv.split(File.pathSeparator, -1)) {
            if (entry.isBlank()) continue;
            Path dir = Path.of(entry);
            for (String name : names) {
                Path candidate = dir.resolve(name);
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                    return Optional.of(candidate.toAbsolutePath().normalize().toString());
                }
            }
        }
        return Optional.empty();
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
