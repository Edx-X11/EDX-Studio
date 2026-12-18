package xyz.etworks.studio.app;

import xyz.etworks.studio.core.ProjectHub;
import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.data.DataRegistry;
import xyz.etworks.studio.tools.GameExporter;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class StudioApp {
    public static void main(String[] args) {
        StudioLookAndFeel.apply(StudioTheme.ROSE_DARK);
        Path projectPath;
        try {
            projectPath = DefaultProjectLocator.locate();
        } catch (java.io.IOException failure) {
            System.err.println("[EDX-Studio] Starter project unavailable: " + failure.getMessage());
            projectPath = Path.of("templates/first-game");
        }
        ProjectHub.ProjectProfile initialProfile = ProjectHub.ProjectProfile.CODE_ONLY;
        Path exportDir = null;
        String exportMode = null;
        String namespace = "rbi";
        String steamAppId = "";
        boolean openHub = false;
        String gameMode = null;
        Path worldFile = null;

        for (String arg : args) {
            if (arg.startsWith("--profile=")) {
                initialProfile = ProjectHub.ProjectProfile.fromId(arg.substring("--profile=".length()));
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
            } else if (arg.startsWith("--game=")) {
                gameMode = arg.substring("--game=".length()).toLowerCase(Locale.ROOT);
            } else if (arg.startsWith("--world=")) {
                worldFile = Path.of(arg.substring("--world=".length()));
            } else if (arg.equals("--help")) {
                System.out.println("Usage: edx-studio [--profile=<...>] [--project=PATH] [--hub]");
                System.out.println("  --game=marshintine [--world=PATH] [--project=PATH]");
                System.out.println("  --target=mc-datapack [--export-dir=PATH] [--namespace=rbi]");
                System.out.println("  --export=standalone|vpm|steam [--export-dir=PATH] [--namespace=rbi] [--steam-app-id=ID]");
                return;
            }
        }

        if (exportMode != null) {
            runCliExport(exportMode, projectPath, exportDir, namespace, steamAppId);
            return;
        }

        if (contains(args, "--headless") || contains(args, "--server")) {
            System.out.println("[EDX-Studio] Headless/server mode: 3D viewport disabled");
            return;
        }
        if (gameMode != null) {
            if (!"marshintine".equals(gameMode)) throw new IllegalArgumentException("Unknown game mode: " + gameMode);
            MarshintineStandalone.launch(projectPath, worldFile);
            return;
        }
        final ProjectHub.ProjectProfile selectedProfile = initialProfile;
        final Path selectedProjectPath = projectPath;
        final boolean showHubOnLaunch = openHub;

        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("[EDX-Studio] Headless environment: profile=" + selectedProfile.id
                + ", project=" + selectedProjectPath);
            return;
        }
        SwingUtilities.invokeLater(() -> {
            StudioMainWindow window = new StudioMainWindow(selectedProjectPath, selectedProfile);
            window.show();
            if (showHubOnLaunch) window.openWelcomeHub();
        });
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
            default -> throw new IllegalArgumentException("Unknown --export target: " + mode);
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
