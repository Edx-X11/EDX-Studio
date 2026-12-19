package xyz.etworks.studio.app;

import xyz.etworks.studio.core.EnvironmentDoctor;
import xyz.etworks.studio.core.OsPlatform;
import xyz.etworks.studio.core.ProjectHub;
import xyz.etworks.studio.core.StudioPaths;
import xyz.etworks.studio.core.StudioSettings;
import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.core.StudioVersion;
import xyz.etworks.studio.data.DataRegistry;
import xyz.etworks.studio.tools.GameExporter;
import xyz.etworks.studio.viewport.ViewportWidget;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class StudioApp {
    private static final String USAGE = """
        Usage: edx-studio [options] [FILE_OR_FOLDER]

          FILE_OR_FOLDER            open a project folder, .rbicrate, .rbis, .rbinbt, .nbt or .schem file
          --profile=ID              code_only (default, 0 MB VRAM), game_3d, modding, app_ui, kernel_os, all
          --project=PATH            project folder to open
          --hub                     show the Welcome / Template Hub
          --cpu-preview             never start OpenGL; draw the 3D scene with the CPU preview
          --doctor                  print the Environment Doctor report and exit
          --version                 print the version and exit
          --game=marshintine [--world=PATH] [--project=PATH]
          --target=mc-datapack [--export-dir=PATH] [--namespace=rbi]
          --export=standalone|vpm|steam [--export-dir=PATH] [--namespace=rbi] [--steam-app-id=ID]

        Environment: EDX_STUDIO_HOME (settings folder), EDX_STUDIO_RENDERER=cpu,
                     EDX_STUDIO_SCALE (UI scale on Linux/BSD), EDX_RBISCRIPT, EDX_QEMU.
        """;

    public static void main(String[] args) {
        configureDesktopIntegration(OsPlatform.current(), System.getenv());

        Path projectPath = null;
        ProjectHub.ProjectProfile initialProfile = ProjectHub.ProjectProfile.CODE_ONLY;
        Path exportDir = null;
        String exportMode = null;
        String namespace = "rbi";
        String steamAppId = "";
        boolean openHub = false;
        boolean doctor = false;
        String gameMode = null;
        Path worldFile = null;
        Path openTarget = null;

        for (String arg : args) {
            try {
                if (arg.startsWith("--profile=")) {
                    String id = arg.substring("--profile=".length());
                    try {
                        initialProfile = ProjectHub.ProjectProfile.fromId(id);
                    } catch (IllegalArgumentException unknown) {
                        System.err.println("[EDX-Studio] Unknown profile '" + id + "'; starting in code_only. "
                            + "Choose one of: code_only, game_3d, modding, app_ui, kernel_os, all.");
                    }
                } else if (arg.equals("--code-only")) {
                    initialProfile = ProjectHub.ProjectProfile.CODE_ONLY;
                } else if (arg.startsWith("--project=")) {
                    projectPath = Path.of(arg.substring("--project=".length()));
                } else if (arg.startsWith("--target=") && arg.substring("--target=".length()).equals("mc-datapack")) {
                    exportMode = "mc-datapack";
                    if (exportDir == null) exportDir = Path.of("build/mc-datapack");
                } else if (arg.startsWith("--export=")) {
                    exportMode = arg.substring("--export=".length()).toLowerCase(Locale.ROOT);
                } else if (arg.startsWith("--export-dir=")) {
                    exportDir = Path.of(arg.substring("--export-dir=".length()));
                } else if (arg.startsWith("--namespace=")) {
                    namespace = arg.substring("--namespace=".length());
                } else if (arg.startsWith("--steam-app-id=")) {
                    steamAppId = arg.substring("--steam-app-id=".length());
                } else if (arg.equals("--hub")) {
                    openHub = true;
                } else if (arg.equals("--cpu-preview") || arg.equals("--renderer=cpu")) {
                    ViewportWidget.setPreferCpuPreview(true);
                } else if (arg.equals("--doctor")) {
                    doctor = true;
                } else if (arg.startsWith("--game=")) {
                    gameMode = arg.substring("--game=".length()).toLowerCase(Locale.ROOT);
                } else if (arg.startsWith("--world=")) {
                    worldFile = Path.of(arg.substring("--world=".length()));
                } else if (arg.equals("--version") || arg.equals("-v")) {
                    System.out.println(StudioVersion.label());
                    return;
                } else if (arg.equals("--help") || arg.equals("-h")) {
                    System.out.println(StudioVersion.label());
                    System.out.print(USAGE);
                    return;
                } else if (arg.startsWith("-psn_")) {
                    // macOS Finder process serial number; ignore.
                } else if (!arg.startsWith("--") && !arg.isBlank()) {
                    openTarget = Path.of(arg);
                } else if (!arg.equals("--headless") && !arg.equals("--server")) {
                    System.err.println("[EDX-Studio] Ignoring unknown option " + arg + " (see --help)");
                }
            } catch (InvalidPathException badPath) {
                System.err.println("[EDX-Studio] Ignoring " + arg + ": " + badPath.getReason());
            }
        }

        if (openTarget != null && projectPath == null && Files.isDirectory(openTarget)) {
            projectPath = openTarget;
            openTarget = null;
        }
        if (projectPath == null) {
            try {
                projectPath = DefaultProjectLocator.locate();
            } catch (java.io.IOException failure) {
                System.err.println("[EDX-Studio] Starter project unavailable: " + failure.getMessage());
                projectPath = Path.of("templates/first-game");
            }
        }

        if (doctor) {
            System.out.print(new EnvironmentDoctor().examine(EnvironmentDoctor.currentInputs(
                ViewportWidget.cpuPreviewRequested() ? "CPU preview (requested)" : "", projectPath)).toText());
            return;
        }
        if (exportMode != null) {
            runCliExport(exportMode, projectPath, exportDir, namespace, steamAppId);
            return;
        }
        if (contains(args, "--headless") || contains(args, "--server")) {
            System.out.println("[EDX-Studio] Headless/server mode: 3D viewport disabled");
            return;
        }
        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("[EDX-Studio] Headless environment: profile=" + initialProfile.id
                + ", project=" + projectPath + ". Use --doctor to check this machine.");
            return;
        }
        StudioLookAndFeel.apply(StudioTheme.ROSE_DARK);
        CrashReporter.install();
        if (gameMode != null) {
            if (!"marshintine".equals(gameMode)) {
                System.err.println("[EDX-Studio] Unknown game mode '" + gameMode + "'. Available: marshintine");
                return;
            }
            MarshintineStandalone.launch(projectPath, worldFile);
            return;
        }

        final ProjectHub.ProjectProfile selectedProfile = initialProfile;
        final Path selectedProjectPath = projectPath;
        final Path assetToOpen = openTarget;
        final boolean hubRequested = openHub;
        SwingUtilities.invokeLater(() -> {
            StudioSettings settings = new StudioSettings(StudioPaths.current().settingsFile());
            boolean firstRun = !settings.getBoolean("firstRunComplete", false);
            StudioMainWindow window = new StudioMainWindow(selectedProjectPath, selectedProfile, assetToOpen);
            window.show();
            installOpenFileHandler(window);
            if (hubRequested || firstRun || window.hubWantedAtStartup()) {
                settings.put("firstRunComplete", true);
                settings.save();
                SwingUtilities.invokeLater(window::openWelcomeHub);
            }
        });
    }

    /**
     * Desktop integration that must happen before the first AWT class loads: app name and
     * menu bar on macOS, crisp scaling and antialiased fonts on Linux/BSD (Windows and macOS
     * report their scale to Java themselves).
     */
    static void configureDesktopIntegration(OsPlatform platform, Map<String, String> env) {
        System.setProperty("swing.boldMetal", "false");
        if (platform.isMac()) {
            System.setProperty("apple.awt.application.name", "EDX-Studio");
            System.setProperty("apple.awt.application.appearance", "system");
            System.setProperty("apple.laf.useScreenMenuBar", "true");
        } else if (!platform.isWindows()) {
            if (System.getProperty("awt.useSystemAAFontSettings") == null) {
                System.setProperty("awt.useSystemAAFontSettings", "on");
            }
            String scale = linuxUiScale(env);
            if (scale != null && System.getProperty("sun.java2d.uiScale") == null) {
                System.setProperty("sun.java2d.uiScale", scale);
            }
        }
    }

    /** Reads EDX_STUDIO_SCALE, then GDK_SCALE/QT_SCALE_FACTOR; returns null for 1x or invalid values. */
    static String linuxUiScale(Map<String, String> env) {
        for (String key : new String[] {"EDX_STUDIO_SCALE", "GDK_SCALE", "QT_SCALE_FACTOR"}) {
            String raw = env.get(key);
            if (raw == null || raw.isBlank()) continue;
            try {
                double value = Double.parseDouble(raw.trim());
                if (value >= 1.0 && value <= 4.0) {
                    return value == 1.0 ? null : (value == Math.rint(value) ? String.valueOf((int) value) : String.valueOf(value));
                }
            } catch (NumberFormatException ignored) {
                // Try the next variable.
            }
        }
        return null;
    }

    private static void installOpenFileHandler(StudioMainWindow window) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_FILE)) {
                Desktop.getDesktop().setOpenFileHandler(event -> SwingUtilities.invokeLater(() -> {
                    for (java.io.File file : event.getFiles()) window.openPath(file.toPath());
                }));
            }
        } catch (RuntimeException unsupported) {
            // Not available on this desktop; command-line file arguments still work.
        }
    }

    private static void runCliExport(String mode, Path projectPath, Path exportDir, String namespace, String steamAppId) {
        if ("mc-datapack".equals(mode)) {
            exportStarterDataPack(projectPath, exportDir == null ? Path.of("build/mc-datapack") : exportDir, namespace);
            return;
        }
        GameExporter.Target target = switch (mode) {
            case "standalone" -> GameExporter.Target.STANDALONE;
            case "vpm" -> GameExporter.Target.VPM;
            case "steam" -> GameExporter.Target.STEAM;
            default -> throw new IllegalArgumentException("Unknown --export target: " + mode + " (use standalone, vpm or steam)");
        };
        Path output = exportDir != null ? exportDir : Path.of("build/export-" + mode + ".zip");
        try {
            var report = new GameExporter().export(target, projectPath, output, namespace, steamAppId, Map.of());
            System.out.println("[EDX-Studio] Exported " + target + " to " + report.output() + " (" + report.files().size() + " files)");
            for (String diag : report.diagnostics()) System.out.println("[EDX-Studio] " + diag);
        } catch (Exception ex) {
            throw new IllegalStateException("Export failed (" + mode + "): " + ex.getMessage(), ex);
        }
    }

    private static void exportStarterDataPack(Path projectPath, Path exportDir, String namespace) {
        try {
            DataRegistry registry = starterDataRegistry(namespace);
            registry.exportMinecraftDataPack(exportDir, namespace);
            System.out.println("[EDX-Studio] Exported Minecraft datapack to " + exportDir);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to export Minecraft datapack for " + projectPath, exception);
        }
    }

    private static DataRegistry starterDataRegistry(String namespace) {
        DataRegistry registry = new DataRegistry();
        registry.clearAndReload(Map.of(
            "data_item", Map.of(namespace + ":rose_blade",
                Map.of("name", "E_DX Rose Blade", "durability", 750, "damage", 9.5)),
            "data_biome", Map.of(namespace + ":marshintine_meadow",
                Map.of("temperature", 0.65, "downfall", 0.8))));
        registry.addTag("items", namespace + ":blades", Set.of(namespace + ":rose_blade"));
        return registry;
    }

    private static boolean contains(String[] args, String expected) {
        for (String arg : args) if (expected.equals(arg)) return true;
        return false;
    }
}
