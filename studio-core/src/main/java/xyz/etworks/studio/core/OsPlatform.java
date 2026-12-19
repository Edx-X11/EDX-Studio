package xyz.etworks.studio.core;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Describes the host operating system, CPU architecture and desktop session.
 *
 * <p>Everything is derived from plain strings (the {@code os.name} / {@code os.arch} system
 * properties and the environment), so every branch is testable on any CI runner.</p>
 */
public record OsPlatform(Family family, Arch arch, DisplayServer displayServer) {
    public enum Family {
        WINDOWS("Windows"), MACOS("macOS"), LINUX("Linux"), FREEBSD("FreeBSD"), OTHER_BSD("BSD"), OTHER("Unix");

        public final String displayName;
        Family(String displayName) { this.displayName = displayName; }
    }

    public enum Arch {
        X64("x64"), ARM64("arm64"), X86("x86"), OTHER("other");

        public final String displayName;
        Arch(String displayName) { this.displayName = displayName; }
    }

    public enum DisplayServer { WIN32, COCOA, WAYLAND, X11, NONE }

    public OsPlatform {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(arch, "arch");
        Objects.requireNonNull(displayServer, "displayServer");
    }

    private static final OsPlatform CURRENT = detect(
        System.getProperty("os.name", ""), System.getProperty("os.arch", ""), System.getenv());

    /** The platform this JVM is running on. */
    public static OsPlatform current() { return CURRENT; }

    public static OsPlatform detect(String osName, String osArch, Map<String, String> env) {
        Family family = family(osName);
        Map<String, String> environment = env == null ? Map.of() : env;
        return new OsPlatform(family, arch(osArch), displayServer(family, environment));
    }

    static Family family(String osName) {
        String name = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (name.startsWith("windows") || name.contains("win32")) return Family.WINDOWS;
        if (name.startsWith("mac") || name.contains("darwin") || name.contains("os x")) return Family.MACOS;
        if (name.contains("freebsd")) return Family.FREEBSD;
        if (name.contains("bsd") || name.contains("dragonfly")) return Family.OTHER_BSD;
        if (name.contains("linux")) return Family.LINUX;
        return Family.OTHER;
    }

    static Arch arch(String osArch) {
        String arch = osArch == null ? "" : osArch.toLowerCase(Locale.ROOT);
        return switch (arch) {
            case "amd64", "x86_64", "x64", "em64t" -> Arch.X64;
            case "aarch64", "arm64" -> Arch.ARM64;
            case "x86", "i386", "i486", "i586", "i686" -> Arch.X86;
            default -> Arch.OTHER;
        };
    }

    static DisplayServer displayServer(Family family, Map<String, String> env) {
        return switch (family) {
            case WINDOWS -> DisplayServer.WIN32;
            case MACOS -> DisplayServer.COCOA;
            default -> {
                String session = env.getOrDefault("XDG_SESSION_TYPE", "").toLowerCase(Locale.ROOT);
                boolean wayland = !env.getOrDefault("WAYLAND_DISPLAY", "").isBlank() || session.equals("wayland");
                boolean x11 = !env.getOrDefault("DISPLAY", "").isBlank();
                // Java 21 Swing draws through XWayland, so DISPLAY decides whether a window can open.
                if (wayland) yield x11 ? DisplayServer.WAYLAND : DisplayServer.NONE;
                yield x11 ? DisplayServer.X11 : DisplayServer.NONE;
            }
        };
    }

    public boolean isWindows() { return family == Family.WINDOWS; }
    public boolean isMac() { return family == Family.MACOS; }
    public boolean isBsd() { return family == Family.FREEBSD || family == Family.OTHER_BSD; }
    public boolean isUnixLike() { return !isWindows(); }

    /** The LWJGL natives classifier for this platform, or empty when LWJGL ships none. */
    public String lwjglNativesClassifier() {
        return switch (family) {
            case WINDOWS -> arch == Arch.ARM64 ? "natives-windows-arm64" : arch == Arch.X86 ? "natives-windows-x86" : "natives-windows";
            case MACOS -> arch == Arch.ARM64 ? "natives-macos-arm64" : "natives-macos";
            case LINUX -> arch == Arch.ARM64 ? "natives-linux-arm64" : "natives-linux";
            case FREEBSD -> "natives-freebsd";
            default -> "";
        };
    }

    /** Short label such as {@code "Windows x64 (Win32)"} or {@code "Linux arm64 (Wayland via XWayland)"}. */
    public String describe() {
        String session = switch (displayServer) {
            case WIN32 -> "Win32";
            case COCOA -> "Cocoa";
            case WAYLAND -> "Wayland via XWayland";
            case X11 -> "X11";
            case NONE -> "no display";
        };
        return family.displayName + " " + arch.displayName + " (" + session + ")";
    }
}
