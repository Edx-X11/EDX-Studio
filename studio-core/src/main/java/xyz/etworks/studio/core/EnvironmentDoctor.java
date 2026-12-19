package xyz.etworks.studio.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Environment Doctor: plain-English checks a new user can act on.
 *
 * <p>It never starts a GPU context or runs an external program; the render mode is passed in
 * by the caller, so the report is the same in CI as on a desktop.</p>
 */
public final class EnvironmentDoctor {
    public enum Status { OK, INFO, WARNING, PROBLEM }

    /** One line of the report. {@code fixId} names the one-click fix the UI should offer, if any. */
    public record Check(String name, Status status, String detail, String fixLabel, String fixId) {
        public Check {
            Objects.requireNonNull(name);
            Objects.requireNonNull(status);
            detail = Objects.requireNonNullElse(detail, "");
            fixLabel = Objects.requireNonNullElse(fixLabel, "");
            fixId = Objects.requireNonNullElse(fixId, "");
        }
        public boolean hasFix() { return !fixId.isEmpty(); }
    }

    public record Report(List<Check> checks) {
        public Report { checks = List.copyOf(checks); }
        public boolean healthy() { return checks.stream().noneMatch(c -> c.status() == Status.PROBLEM); }
        public long count(Status status) { return checks.stream().filter(c -> c.status() == status).count(); }

        /** One-line badge text, e.g. {@code "All good · 6 checks"}. */
        public String summary() {
            long problems = count(Status.PROBLEM), warnings = count(Status.WARNING);
            if (problems > 0) return problems + (problems == 1 ? " problem" : " problems") + " to fix";
            if (warnings > 0) return "Ready · " + warnings + (warnings == 1 ? " suggestion" : " suggestions");
            return "All good · " + checks.size() + " checks";
        }

        public String toText() {
            StringBuilder out = new StringBuilder("EDX-Studio Environment Doctor\n");
            for (Check check : checks) {
                out.append(String.format("  [%-7s] %s: %s", check.status(), check.name(), check.detail()));
                if (check.hasFix()) out.append("  -> ").append(check.fixLabel());
                out.append('\n');
            }
            return out.append("Summary: ").append(summary().replace("·", "-")).append('\n').toString();
        }
    }

    /** Inputs gathered by the caller; the Doctor itself only reads them. */
    public record Inputs(
        int javaFeatureVersion,
        String javaVendor,
        OsPlatform platform,
        boolean headless,
        String renderMode,
        Path projectDir,
        Path settingsDir,
        long maxHeapBytes,
        ExecutableLocator locator,
        Predicate<Path> writable
    ) {}

    public static final String FIX_LOCATE_RBIS = "locate-rbis";
    public static final String FIX_CPU_PREVIEW = "cpu-preview";
    public static final String FIX_CHOOSE_PROJECT = "choose-project";
    public static final String FIX_OPEN_SETTINGS = "open-settings";

    public Report examine(Inputs in) {
        List<Check> checks = new ArrayList<>();
        if (in.javaFeatureVersion() >= 21) {
            checks.add(new Check("Java runtime", Status.OK,
                "Java " + in.javaFeatureVersion() + " (" + in.javaVendor() + ")", "", ""));
        } else {
            checks.add(new Check("Java runtime", Status.PROBLEM,
                "Java " + in.javaFeatureVersion() + " found; EDX-Studio needs Java 21 or newer. The installers bundle their own Java.",
                "", ""));
        }

        OsPlatform platform = in.platform();
        checks.add(new Check("Operating system", Status.INFO, platform.describe(), "", ""));
        if (!in.headless() && platform.displayServer() == OsPlatform.DisplayServer.NONE && !platform.isWindows() && !platform.isMac()) {
            checks.add(new Check("Display", Status.WARNING,
                "No X11/XWayland display variable found. Windows may not open; on Wayland enable XWayland.", "", ""));
        }

        String render = Objects.requireNonNullElse(in.renderMode(), "");
        if (render.toLowerCase(java.util.Locale.ROOT).contains("cpu")) {
            checks.add(new Check("3D rendering", Status.INFO, render, "", ""));
        } else if (render.isBlank()) {
            checks.add(new Check("3D rendering", Status.INFO, "Not started (Code mode uses 0 MB VRAM)", "", ""));
        } else {
            checks.add(new Check("3D rendering", Status.OK, render, "Switch to CPU Preview", FIX_CPU_PREVIEW));
        }

        var rbis = in.locator().find("rbis", "EDX_RBISCRIPT");
        checks.add(rbis.isPresent()
            ? new Check("RBIScript CLI", Status.OK, "rbis at " + rbis.get(), "", "")
            : new Check("RBIScript CLI", Status.WARNING,
                "rbis was not found. The editor works without it; install RBIScript to run and build your scripts.",
                "Install / Locate RBIScript", FIX_LOCATE_RBIS));

        var qemu = in.locator().find(platform.isWindows() ? "qemu-system-x86_64.exe" : "qemu-system-x86_64", "EDX_QEMU");
        checks.add(qemu.isPresent()
            ? new Check("QEMU (Kernel & OS)", Status.OK, qemu.get().toString(), "", "")
            : new Check("QEMU (Kernel & OS)", Status.INFO, "Optional. Only needed to boot RBI OS images.", "", ""));

        Path project = in.projectDir();
        if (project == null) {
            checks.add(new Check("Project folder", Status.WARNING, "No project open.", "Open or create a project", FIX_CHOOSE_PROJECT));
        } else if (!Files.isDirectory(project)) {
            checks.add(new Check("Project folder", Status.PROBLEM, project + " does not exist.", "Choose another folder", FIX_CHOOSE_PROJECT));
        } else if (!in.writable().test(project)) {
            checks.add(new Check("Project folder", Status.PROBLEM, project + " is read-only, so saves will fail.",
                "Choose another folder", FIX_CHOOSE_PROJECT));
        } else {
            checks.add(new Check("Project folder", Status.OK, project + " (writable)", "", ""));
        }

        Path settings = in.settingsDir();
        if (settings != null && in.writable().test(settings)) {
            checks.add(new Check("Settings folder", Status.OK, settings.toString(), "Open folder", FIX_OPEN_SETTINGS));
        } else {
            checks.add(new Check("Settings folder", Status.WARNING,
                (settings == null ? "Unknown" : settings) + " is not writable; recent projects and layout will not be remembered. Set EDX_STUDIO_HOME to a writable folder.",
                "", ""));
        }

        long mib = in.maxHeapBytes() / (1024 * 1024);
        checks.add(mib >= 1024
            ? new Check("Memory", Status.OK, mib + " MiB available to EDX-Studio", "", "")
            : new Check("Memory", Status.WARNING, mib + " MiB available; large voxel worlds and bakes like 2 GiB or more.", "", ""));
        return new Report(checks);
    }

    /** Gathers inputs from the running JVM. {@code renderMode} may be empty in Code mode. */
    public static Inputs currentInputs(String renderMode, Path projectDir) {
        return new Inputs(
            Runtime.version().feature(),
            System.getProperty("java.vendor", "unknown vendor"),
            OsPlatform.current(),
            java.awt.GraphicsEnvironment.isHeadless(),
            renderMode,
            projectDir,
            StudioPaths.current().configDir(),
            Runtime.getRuntime().maxMemory(),
            new ExecutableLocator(),
            StudioPaths::ensureWritable);
    }
}
