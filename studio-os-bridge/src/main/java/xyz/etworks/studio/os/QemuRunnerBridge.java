package xyz.etworks.studio.os;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import xyz.etworks.studio.core.ExecutableLocator;
import xyz.etworks.studio.core.OsPlatform;

/** Optional QEMU process adapter. Probe and launch failures are returned as diagnostics. */
public final class QemuRunnerBridge implements AutoCloseable {
    public enum Marker { PASS, KERNEL_PANIC, INFO }
    public record SerialEvent(String text, Marker marker) {}
    public record Availability(Path executable, String diagnostic) {
        public boolean available() { return executable != null; }
    }
    public record LaunchResult(boolean started, String diagnostic) {}

    private final Availability availability;
    private final String osName;
    private volatile Process process;
    private volatile Socket monitor;
    private volatile BufferedWriter serialInput;
    private volatile Consumer<SerialEvent> serialListener = ignored -> {};
    private volatile Consumer<String> exitListener = ignored -> {};
    private volatile String diagnostic;
    private volatile boolean closed;

    public QemuRunnerBridge() {
        this(System.getenv(), System.getProperty("os.name", "unknown"));
    }
    public QemuRunnerBridge(Map<String, String> environment, String osName) {
        this.osName = Objects.requireNonNullElse(osName, "unknown");
        this.availability = locate(environment == null ? Map.of() : environment, this.osName);
        this.diagnostic = availability.diagnostic();
    }

    public Availability availability() { return availability; }
    public String diagnostic() { return diagnostic; }
    public boolean isRunning() { Process current = process; return current != null && current.isAlive(); }
    public void setSerialListener(Consumer<SerialEvent> listener) { serialListener = listener == null ? ignored -> {} : listener; }
    public void setExitListener(Consumer<String> listener) { exitListener = listener == null ? ignored -> {} : listener; }

    public LaunchResult start(Path iso) {
        if (!availability.available()) {
            diagnostic = availability.diagnostic();
            return new LaunchResult(false, diagnostic);
        }
        if (iso == null || !Files.isRegularFile(iso) || !iso.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".iso")) {
            diagnostic = "Select an existing .iso image before starting QEMU.";
            return new LaunchResult(false, diagnostic);
        }
        if (isRunning()) return new LaunchResult(true, "QEMU is already running.");
        closed = false;
        try {
            int monitorPort = availablePort();
            List<String> command = buildCommand(availability.executable(), iso, monitorPort, 512);
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            serialInput = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            Process started = process;
            Thread.startVirtualThread(() -> pumpSerial(started));
            Thread.startVirtualThread(() -> {
                try {
                    int exitCode = started.waitFor();
                    if (!closed) {
                        diagnostic = "QEMU exited with code " + exitCode + ".";
                        exitListener.accept(diagnostic);
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            Thread.startVirtualThread(() -> connectMonitor(started, monitorPort));
            diagnostic = "QEMU started with COM1 on the RB-Term console.";
            return new LaunchResult(true, diagnostic);
        } catch (IOException | RuntimeException failure) {
            diagnostic = "Could not start QEMU: " + safeMessage(failure);
            return new LaunchResult(false, diagnostic);
        }
    }

    /** Returns the exact argument vector used by start, without shell expansion. */
    public static List<String> buildCommand(Path executable, Path iso, int monitorPort, int memoryMiB) {
        Objects.requireNonNull(executable); Objects.requireNonNull(iso);
        if (monitorPort < 1 || monitorPort > 65535) throw new IllegalArgumentException("Monitor port is out of range");
        if (memoryMiB < 64 || memoryMiB > 65536) throw new IllegalArgumentException("Memory must be between 64 and 65536 MiB");
        return List.of(executable.toString(), "-machine", "q35", "-m", Integer.toString(memoryMiB),
            "-cdrom", iso.toAbsolutePath().normalize().toString(), "-boot", "d", "-display", "none",
            "-serial", "stdio", "-monitor", "tcp:127.0.0.1:" + monitorPort + ",server,nowait");
    }

    /** Injects a validated QEMU monitor key (for example ENTER, a, or ctrl-alt-delete). */
    public boolean sendPs2Key(String key) {
        if (key == null || !key.matches("[A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*")) {
            diagnostic = "Unsupported PS/2 key name.";
            return false;
        }
        if (!isRunning()) { diagnostic = "Start QEMU before sending a PS/2 key."; return false; }
        Socket socket = monitor;
        if (socket == null || socket.isClosed()) { diagnostic = "QEMU monitor is not connected yet."; return false; }
        try {
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
            writer.write("sendkey " + key.toLowerCase(Locale.ROOT));
            writer.newLine(); writer.flush();
            diagnostic = "Sent PS/2 key " + key + ".";
            return true;
        } catch (IOException failure) {
            diagnostic = "Could not send PS/2 key: " + safeMessage(failure);
            return false;
        }
    }

    /** Sends UTF-8 serial-console input to the guest's COM1 stream. */
    public boolean sendSerial(String text) {
        if (text == null) return false;
        BufferedWriter writer = serialInput;
        if (!isRunning() || writer == null) { diagnostic = "Start QEMU before sending serial input."; return false; }
        try {
            synchronized (writer) { writer.write(text); writer.flush(); }
            return true;
        } catch (IOException failure) {
            diagnostic = "Could not write to guest serial: " + safeMessage(failure);
            return false;
        }
    }

    @Override public void close() {
        closed = true;
        Socket socket = monitor; monitor = null;
        if (socket != null) try { socket.close(); } catch (IOException ignored) { }
        Process current = process; process = null;
        if (current != null && current.isAlive()) {
            current.destroy();
            try {
                if (!current.waitFor(1500, TimeUnit.MILLISECONDS)) current.destroyForcibly();
            } catch (InterruptedException interrupted) {
                current.destroyForcibly();
                Thread.currentThread().interrupt();
            }
        }
        BufferedWriter writer = serialInput; serialInput = null;
        if (writer != null) try { writer.close(); } catch (IOException ignored) { }
    }

    /**
     * Finds QEMU on PATH, in the folders installers use (Program Files\\qemu, Homebrew,
     * /usr/local/bin on FreeBSD), or at the {@code EDX_QEMU} override.
     */
    public static Availability locate(Map<String, String> environment, String osName) {
        Map<String, String> env = environment == null ? Map.of() : environment;
        OsPlatform platform = OsPlatform.detect(osName, System.getProperty("os.arch", ""), env);
        String executable = platform.isWindows() ? "qemu-system-x86_64.exe" : "qemu-system-x86_64";
        String home = env.getOrDefault("HOME", env.getOrDefault("USERPROFILE", System.getProperty("user.home", ".")));
        var found = new ExecutableLocator(platform, env, home).find(executable, "EDX_QEMU");
        if (found.isPresent()) return new Availability(found.get().toAbsolutePath(), "");
        String hint = switch (platform.family()) {
            case WINDOWS -> "Install QEMU for Windows from https://www.qemu.org/download/ (it installs to C:\\Program Files\\qemu)";
            case MACOS -> "Install QEMU for macOS with 'brew install qemu'";
            case FREEBSD, OTHER_BSD -> "Install QEMU for BSD with 'pkg install qemu'";
            default -> "Install QEMU for Linux with your package manager (for example 'sudo apt install qemu-system-x86')";
        };
        return new Availability(null, "qemu-system-x86_64 was not found. " + hint
            + ", or set EDX_QEMU to its full path, then restart EDX-Studio.");
    }

    private void pumpSerial(Process source) {
        try (var input = source.getInputStream()) {
            byte[] buffer = new byte[1024];
            StringBuilder line = new StringBuilder();
            int count;
            while ((count = input.read(buffer)) >= 0) {
                for (int i = 0; i < count; i++) {
                    char c = (char)(buffer[i] & 0xff);
                    if (c == '\n' || c == '\r') {
                        if (!line.isEmpty()) publishLine(line.toString());
                        line.setLength(0);
                    } else if (line.length() < 16384) line.append(c);
                }
            }
            if (!line.isEmpty()) publishLine(line.toString());
        } catch (IOException failure) {
            if (!closed) {
                diagnostic = "Serial console ended: " + safeMessage(failure);
                exitListener.accept(diagnostic);
            }
        }
    }
    private void publishLine(String line) {
        String upper = line.toUpperCase(Locale.ROOT);
        Marker marker = upper.contains("[KERNEL PANIC]") ? Marker.KERNEL_PANIC
            : upper.contains("[PASS]") ? Marker.PASS : Marker.INFO;
        serialListener.accept(new SerialEvent(line, marker));
    }
    private void connectMonitor(Process source, int port) {
        for (int attempt = 0; attempt < 40 && source.isAlive() && !closed; attempt++) {
            try {
                Socket candidate = new Socket("127.0.0.1", port);
                candidate.setTcpNoDelay(true);
                monitor = candidate;
                return;
            } catch (IOException ignored) {
                try { Thread.sleep(100); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
            }
        }
    }
    private static int availablePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) { return socket.getLocalPort(); }
    }
    private static String safeMessage(Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
