package xyz.etworks.studio.app;

import xyz.etworks.studio.core.ProjectHub;
import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.data.DataRegistry;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

public final class StudioApp {
    public static void main(String[] args) {
        Path projectPath;
        try { projectPath = DefaultProjectLocator.locate(); }
        catch (java.io.IOException failure) {
            System.err.println("[EDX-Studio] Starter project unavailable: " + failure.getMessage());
            projectPath = Path.of("templates/first-game");
        }
        ProjectHub.ProjectProfile initialProfile = ProjectHub.ProjectProfile.CODE_ONLY;
        Path exportDir = null;
        String namespace = "rbi";
        for (String arg : args) {
            if (arg.startsWith("--profile="))
                initialProfile = ProjectHub.ProjectProfile.fromId(arg.substring("--profile=".length()));
            else if (arg.equals("--code-only"))
                initialProfile = ProjectHub.ProjectProfile.CODE_ONLY;
            else if (arg.startsWith("--project="))
                projectPath = Path.of(arg.substring("--project=".length()));
            else if (arg.startsWith("--target=")
                    && arg.substring("--target=".length()).equals("mc-datapack"))
                exportDir = Path.of("build/mc-datapack");
            else if (arg.startsWith("--export-dir="))
                exportDir = Path.of(arg.substring("--export-dir=".length()));
            else if (arg.startsWith("--namespace="))
                namespace = arg.substring("--namespace=".length());
            else if (arg.equals("--help")) {
                System.out.println("Usage: edx-studio [--profile=<...>] [--project=PATH]");
                System.out.println("  --target=mc-datapack [--export-dir=PATH] [--namespace=rbi]");
                return;
            }
        }

        if (exportDir != null) {
            exportStarterDataPack(projectPath, exportDir, namespace);
            return;
        }

        if (contains(args, "--headless") || contains(args, "--server")) {
            System.out.println("[EDX-Studio] Headless/server mode: 3D viewport disabled");
            return;
        }
        final ProjectHub.ProjectProfile selectedProfile = initialProfile;
        final Path selectedProjectPath = projectPath;

        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("[EDX-Studio] Headless environment: profile=" + selectedProfile.id
                + ", project=" + selectedProjectPath);
            return;
        }
        SwingUtilities.invokeLater(() -> new StudioMainWindow(selectedProjectPath, selectedProfile).show());
    }

    private static void showProjectHub(Path projectPath, ProjectHub.ProjectProfile initialProfile) {
        StudioTheme theme = StudioTheme.ROSE_DARK;
        JFrame frame = new JFrame("EDX-Studio — Project Type Selector");
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setSize(760, 500);
        frame.setLocationRelativeTo(null);

        JPanel panel = new JPanel(new BorderLayout(16, 16));
        panel.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
        applyTheme(panel, theme);

        JLabel title = new JLabel("EDX-Studio");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 28f));
        title.setForeground(Color.decode(theme.text()));
        JLabel subtitle = new JLabel("Choose a project workspace profile");
        subtitle.setForeground(Color.decode(theme.accent()));
        JPanel heading = new JPanel(new GridLayout(2, 1, 0, 8));
        heading.setOpaque(false);
        heading.add(title);
        heading.add(subtitle);
        panel.add(heading, BorderLayout.NORTH);

        JComboBox<ProjectHub.ProjectProfile> profiles =
            new JComboBox<>(ProjectHub.ProjectProfile.values());
        profiles.setSelectedItem(initialProfile);
        profiles.setRenderer((list, value, index, selected, focused) -> {
            JLabel label = new JLabel(value == null ? "" : value.id);
            label.setOpaque(selected);
            label.setBackground(Color.decode(theme.surface()));
            label.setForeground(Color.decode(theme.text()));
            label.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
            return label;
        });
        JLabel details = new JLabel();
        details.setForeground(Color.decode(theme.text()));
        Runnable updateDetails = () -> {
            ProjectHub.ProjectProfile profile = (ProjectHub.ProjectProfile) profiles.getSelectedItem();
            if (profile != null) {
                String renderer = profile.initializes3dRenderer
                    ? "3D workspace selected (renderer backend is not yet included)"
                    : "No 3D renderer initialization";
                details.setText("<html><body style='width: 480px'>" + renderer
                    + "<br>Workspaces: " + profile.activeWorkspaces + "</body></html>");
            }
        };
        profiles.addActionListener(event -> updateDetails.run());
        updateDetails.run();

        JPanel selector = new JPanel(new GridLayout(3, 1, 0, 12));
        selector.setOpaque(false);
        selector.add(new JLabel("Project profile"));
        selector.add(profiles);
        selector.add(details);
        panel.add(selector, BorderLayout.CENTER);

        JButton open = new JButton("Open project");
        JCheckBox lightTheme = new JCheckBox("Rose Dawn light theme");
        lightTheme.setOpaque(false);
        lightTheme.setForeground(Color.decode(theme.text()));
        open.addActionListener(event -> {
            ProjectHub.ProjectProfile profile = (ProjectHub.ProjectProfile) profiles.getSelectedItem();
            if (profile == null) return;
            ProjectHub.StudioSession session = ProjectHub.openProject(
                projectName(projectPath), projectPath, profile, !lightTheme.isSelected());
            frame.dispose();
            showWorkspaceWindow(session);
        });
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(new JLabel("Project: " + projectPath), BorderLayout.WEST);
        footer.add(lightTheme, BorderLayout.CENTER);
        footer.add(open, BorderLayout.EAST);
        panel.add(footer, BorderLayout.SOUTH);

        frame.setContentPane(panel);
        frame.setVisible(true);
    }

    private static void showWorkspaceWindow(ProjectHub.StudioSession session) {
        JFrame frame = new JFrame("EDX-Studio — " + session.projectName());
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setSize(1400, 900);
        frame.setLocationRelativeTo(null);
        JPanel panel = new JPanel(new BorderLayout());
        applyTheme(panel, session.theme());

        JLabel title = new JLabel("EDX-Studio  /  " + session.profile().id);
        title.setForeground(Color.decode(session.theme().text()));
        title.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
        panel.add(title, BorderLayout.NORTH);

        JTabbedPane workspaces = new JTabbedPane();
        for (ProjectHub.Workspace workspace : ProjectHub.Workspace.values()) {
            if (!session.profile().activeWorkspaces.contains(workspace)) continue;
            JComponent content;
            if (workspace == ProjectHub.Workspace.CODE_AI) content = new RbiEditorPanel(session.theme());
            else if (workspace == ProjectHub.Workspace.TEXTURE_2D) content = new TextureCanvasPanel(session.theme());
            else {
                JLabel placeholder = new JLabel(workspace.name().replace('_', ' '), SwingConstants.CENTER);
                placeholder.setForeground(Color.decode(session.theme().text()));
                placeholder.setOpaque(true); placeholder.setBackground(Color.decode(session.theme().surface()));
                content = placeholder;
            }
            workspaces.addTab(workspace.name().replace('_', ' '), content);
        }
        if (session.profile().initializes3dRenderer)
            workspaces.addTab("Vulkan", new VulkanStatusPanel(session.theme()));
        panel.add(workspaces, BorderLayout.CENTER);

        DataRegistry dataRegistry = starterDataRegistry();
        JLabel status = new JLabel("F6 reload: " + dataRegistry.reloadCount() + " data entries");
        status.setForeground(Color.decode(session.theme().text()));
        status.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
        panel.add(status, BorderLayout.SOUTH);
        workspaces.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
            .put(KeyStroke.getKeyStroke("F6"), "edx.reload");
        workspaces.getActionMap().put("edx.reload", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                dataRegistry.clearAndReload(starterDataSnapshot());
                status.setText("F6 reload: " + dataRegistry.reloadCount() + " data entries");
            }
        });
        frame.setContentPane(panel);
        frame.setVisible(true);
    }

    private static void exportStarterDataPack(Path projectPath, Path exportDir, String namespace) {
        try {
            DataRegistry registry = starterDataRegistry(namespace);
            registry.exportMinecraftDataPack(exportDir, namespace);
            System.out.println("[EDX-Studio] Exported Minecraft datapack to " + exportDir);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to export Minecraft datapack for "
                + projectPath, exception);
        }
    }

    private static DataRegistry starterDataRegistry() {
        return starterDataRegistry("rbi");
    }

    private static DataRegistry starterDataRegistry(String namespace) {
        DataRegistry registry = new DataRegistry();
        registry.clearAndReload(starterDataSnapshot(namespace));
        registry.addTag("items", namespace + ":blades", Set.of(namespace + ":rose_blade"));
        return registry;
    }

    private static Map<String, Map<String, Map<String, Object>>> starterDataSnapshot() {
        return starterDataSnapshot("rbi");
    }

    private static Map<String, Map<String, Map<String, Object>>> starterDataSnapshot(String namespace) {
        return Map.of(
            "data_item", Map.of(namespace + ":rose_blade",
                Map.of("name", "E_DX Rose Blade", "durability", 750, "damage", 9.5)),
            "data_biome", Map.of(namespace + ":marshintine_meadow",
                Map.of("temperature", 0.65, "downfall", 0.8)));
    }

    private static void applyTheme(JComponent component, StudioTheme theme) {
        component.setBackground(Color.decode(theme.background()));
        component.setForeground(Color.decode(theme.text()));
    }

    private static String projectName(Path projectPath) {
        Path name = projectPath.getFileName();
        return name == null ? "Untitled" : name.toString();
    }

    private static boolean contains(String[] args, String expected) {
        for (String arg : args) if (expected.equals(arg)) return true;
        return false;
    }
}
