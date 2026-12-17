package xyz.etworks.studio.os;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;

public final class ExternalCommandBridge {
    public record CommandResult(int exitCode, String standardOutput, String standardError) {}

    public enum ExternalTool {
        RB_FILES("RB-Files"),
        RB_TERM("RB-Term"),
        RBIScript("RBIScript"),
        RBICRATE("rbicrate"),
        RBI("rbi"),
        RBI_TERRAIN("RBI-Terrain"),
        RBI_SEEDGEN("RBI-Seedgen"),
        E_DX_ROSE("E_DX-Rose"),
        QEMU("qemu");

        private final String executableName;

        ExternalTool(String executableName) {
            this.executableName = executableName;
        }

        public String executableName() {
            String override = System.getenv("EDX_" + name());
            return override == null || override.isBlank() ? executableName : override;
        }
    }

    public CommandResult runTool(ExternalTool tool, List<String> arguments, Duration timeout)
            throws IOException, InterruptedException, java.util.concurrent.TimeoutException {
        Objects.requireNonNull(tool, "tool");
        Objects.requireNonNull(arguments, "arguments");
        List<String> command = new ArrayList<>(arguments.size() + 1);
        command.add(tool.executableName());
        command.addAll(arguments);
        return run(command, timeout);
    }

    public boolean isAvailable(ExternalTool tool) {
        return isExecutableAvailable(tool.executableName());
    }

    public CommandResult run(List<String> command, Duration timeout)
            throws IOException, InterruptedException, java.util.concurrent.TimeoutException {
        if (command == null || command.isEmpty()) throw new IllegalArgumentException("Command is required");
        if (timeout == null || timeout.isZero() || timeout.isNegative())
            throw new IllegalArgumentException("Timeout must be positive");
        Process process = new ProcessBuilder(command).redirectErrorStream(false).start();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var stdoutFuture = executor.submit(() -> new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            var stderrFuture = executor.submit(() -> new String(process.getErrorStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            boolean finished;
            try {
                finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException exception) {
                process.destroy();
                if (!process.waitFor(1, TimeUnit.SECONDS)) process.destroyForcibly();
                Thread.currentThread().interrupt();
                throw exception;
            }
            if (!finished) {
                process.destroy();
                if (!process.waitFor(1, TimeUnit.SECONDS)) process.destroyForcibly();
                throw new java.util.concurrent.TimeoutException("Command timed out");
            }
            String stdout = stdoutFuture.get();
            String stderr = stderrFuture.get();
            return new CommandResult(process.exitValue(), stdout, stderr);
        } catch (java.util.concurrent.ExecutionException exception) {
            throw new IOException("Unable to read command output", exception.getCause());
        }
    }

    public boolean isExecutableAvailable(String executable) {
        if (executable == null || executable.isBlank()) return false;
        if (executable.indexOf('/') >= 0 || executable.indexOf(java.io.File.separatorChar) >= 0) {
            Path candidate = Path.of(executable);
            return Files.isExecutable(candidate) && Files.isRegularFile(candidate);
        }
        String path = System.getenv("PATH");
        if (path == null) return false;
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        for (String directory : path.split(java.io.File.pathSeparator)) {
            List<String> candidates = windows
                ? List.of(executable, executable + ".exe", executable + ".cmd", executable + ".bat")
                : List.of(executable);
            for (String candidateName : candidates) {
                Path candidate = Path.of(directory, candidateName);
                if (Files.isExecutable(candidate) && Files.isRegularFile(candidate)) return true;
            }
        }
        return false;
    }
}
