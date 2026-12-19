package xyz.etworks.studio.core;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Finds command-line tools without spawning {@code which}/{@code where}.
 *
 * <p>Besides {@code PATH} it checks the folders package managers use but that a desktop
 * launcher often leaves off {@code PATH}: Homebrew and MacPorts on macOS (apps started from
 * Finder get a minimal PATH), {@code ~/.local/bin}, {@code ~/.cargo/bin}, Snap,
 * {@code /usr/local/bin} on FreeBSD, npm's global folder and {@code Program Files\qemu} on
 * Windows. Malformed PATH entries (for example stray quotes on Windows) are skipped rather
 * than throwing.</p>
 */
public final class ExecutableLocator {
    private final OsPlatform platform;
    private final Map<String, String> env;
    private final Path home;

    public ExecutableLocator() {
        this(OsPlatform.current(), System.getenv(), System.getProperty("user.home", "."));
    }

    public ExecutableLocator(OsPlatform platform, Map<String, String> env, String userHome) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.env = env == null ? Map.of() : Map.copyOf(env);
        Path parsed = parse(userHome);
        this.home = parsed == null ? Path.of(".") : parsed;
    }

    /** An override such as {@code EDX_RBISCRIPT=/opt/rbis/bin/rbis} wins over every search. */
    public Optional<Path> find(String executable, String overrideVariable) {
        if (overrideVariable != null) {
            String override = env.get(overrideVariable);
            if (override != null && !override.isBlank()) {
                Path candidate = parse(override.trim());
                if (candidate != null && candidate.isAbsolute()) {
                    return usable(candidate) ? Optional.of(candidate.normalize()) : Optional.empty();
                }
                return find(override.trim());
            }
        }
        return find(executable);
    }

    public Optional<Path> find(String executable) {
        if (executable == null || executable.isBlank()) return Optional.empty();
        String name = executable.trim();
        if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) {
            Path direct = parse(name);
            return direct != null && usable(direct) ? Optional.of(direct.toAbsolutePath().normalize()) : Optional.empty();
        }
        List<String> names = candidateNames(name);
        for (Path dir : searchDirectories()) {
            for (String candidateName : names) {
                Path candidate;
                try {
                    candidate = dir.resolve(candidateName);
                } catch (InvalidPathException invalid) {
                    continue;
                }
                if (usable(candidate)) return Optional.of(candidate.toAbsolutePath().normalize());
            }
        }
        return Optional.empty();
    }

    public boolean isAvailable(String executable) { return find(executable).isPresent(); }

    /** PATH entries first, then the well-known install folders for this platform, without duplicates. */
    public List<Path> searchDirectories() {
        Set<Path> dirs = new LinkedHashSet<>();
        String pathValue = env.getOrDefault("PATH", env.getOrDefault("Path", ""));
        String separator = platform.isWindows() ? ";" : ":";
        for (String entry : pathValue.split(java.util.regex.Pattern.quote(separator))) {
            String cleaned = entry.trim();
            if (cleaned.length() >= 2 && cleaned.startsWith("\"") && cleaned.endsWith("\"")) {
                cleaned = cleaned.substring(1, cleaned.length() - 1);
            }
            Path dir = parse(cleaned);
            if (dir != null) dirs.add(dir);
        }
        for (String extra : wellKnownDirectories()) {
            Path dir = parse(extra);
            if (dir != null) dirs.add(dir);
        }
        return List.copyOf(dirs);
    }

    private List<String> wellKnownDirectories() {
        List<String> dirs = new ArrayList<>();
        String h = home.toString();
        switch (platform.family()) {
            case WINDOWS -> {
                String programFiles = env.getOrDefault("ProgramFiles", "C:\\Program Files");
                String localAppData = env.getOrDefault("LOCALAPPDATA", h + "\\AppData\\Local");
                String appData = env.getOrDefault("APPDATA", h + "\\AppData\\Roaming");
                dirs.add(programFiles + "\\qemu");
                dirs.add(appData + "\\npm");
                dirs.add(localAppData + "\\Microsoft\\WindowsApps");
                dirs.add(localAppData + "\\Programs\\RBIScript\\bin");
                dirs.add(h + "\\.local\\bin");
                dirs.add(h + "\\.cargo\\bin");
            }
            case MACOS -> {
                dirs.add("/opt/homebrew/bin");
                dirs.add("/usr/local/bin");
                dirs.add("/opt/local/bin");
                dirs.add(h + "/.local/bin");
                dirs.add(h + "/.cargo/bin");
                dirs.add(h + "/bin");
                dirs.add("/usr/bin");
            }
            case FREEBSD, OTHER_BSD -> {
                dirs.add("/usr/local/bin");
                dirs.add("/usr/local/sbin");
                dirs.add("/usr/pkg/bin");
                dirs.add(h + "/.local/bin");
                dirs.add(h + "/bin");
                dirs.add("/usr/bin");
            }
            default -> {
                dirs.add("/usr/local/bin");
                dirs.add("/usr/bin");
                dirs.add(h + "/.local/bin");
                dirs.add(h + "/.cargo/bin");
                dirs.add(h + "/bin");
                dirs.add("/snap/bin");
                dirs.add("/var/lib/flatpak/exports/bin");
            }
        }
        return dirs;
    }

    private List<String> candidateNames(String name) {
        if (!platform.isWindows()) return List.of(name);
        List<String> names = new ArrayList<>();
        String lower = name.toLowerCase(Locale.ROOT);
        String pathExt = env.getOrDefault("PATHEXT", ".COM;.EXE;.BAT;.CMD");
        List<String> extensions = new ArrayList<>();
        for (String ext : pathExt.split(";")) if (!ext.isBlank()) extensions.add(ext.trim().toLowerCase(Locale.ROOT));
        boolean hasExtension = extensions.stream().anyMatch(lower::endsWith);
        if (hasExtension) names.add(name);
        for (String ext : extensions) names.add(name + ext);
        if (!hasExtension) names.add(name);
        return names;
    }

    private boolean usable(Path candidate) {
        try {
            return Files.isRegularFile(candidate) && (platform.isWindows() || Files.isExecutable(candidate));
        } catch (SecurityException denied) {
            return false;
        }
    }

    private static Path parse(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Path.of(value);
        } catch (InvalidPathException invalid) {
            return null;
        }
    }
}
