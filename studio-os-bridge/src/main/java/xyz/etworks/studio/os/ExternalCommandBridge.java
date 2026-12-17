package xyz.etworks.studio.os;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;

public final class ExternalCommandBridge {
    public record CommandResult(int exitCode, String standardOutput, String standardError) {}

    public CommandResult run(List<String> command, Duration timeout)
            throws IOException, InterruptedException, java.util.concurrent.TimeoutException {
        if (command == null || command.isEmpty()) throw new IllegalArgumentException("Command is required");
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
