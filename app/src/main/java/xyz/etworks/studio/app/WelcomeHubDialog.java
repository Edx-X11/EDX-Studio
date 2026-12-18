package xyz.etworks.studio.app;

import xyz.etworks.studio.core.ProjectHub;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.function.BiConsumer;

/** Visual Welcome / Project Template Hub with profile cards and 0 MB VRAM awareness. */
final class WelcomeHubDialog {
    private record TemplateCard(
        String title,
        ProjectHub.ProjectProfile profile,
        String summary,
        String gpuNote
    ) {}

    private static final TemplateCard[] CARDS = {
        new TemplateCard("Code-Only RBIScript", ProjectHub.ProjectProfile.CODE_ONLY,
            "Multi-tab RBIScript editor, syntax diagnostics, NBT/rbinbt tools, and offline AI diff.",
            "0 MB VRAM · No 3D context initialized"),
        new TemplateCard("3D World & GI Game", ProjectHub.ProjectProfile.GAME_3D,
            "3D Viewport, RBI Atmos skybox, Bakery GI, Cuboid/Voxel modeler, and 2-player playtest.",
            "OpenGL 3.3 + Vulkan 1.3 probe"),
        new TemplateCard("Voxel & Modding Crate", ProjectHub.ProjectProfile.MODDING,
            "Cuboid/Bone UV modeler, 2D Texture Studio, Quest logic graph, and .rbicrate packing.",
            "3D Modeler + Texture Studio"),
        new TemplateCard("Marshintine Voxel Sandbox (Alpha)", ProjectHub.ProjectProfile.GAME_3D,
            "First-person block sandbox: 9-slot hotbar, break/place, CPU lighting, mob goals, and region .rbicrate saves.",
            "CPU gameplay · no Vulkan/RTX claim"),
        new TemplateCard("Desktop App / UI", ProjectHub.ProjectProfile.APP_UI,
            "RBIScript UI tooling and data registry editor without heavy 3D overhead.",
            "0 MB VRAM · No 3D context initialized"),
        new TemplateCard("RBI Kernel & OS", ProjectHub.ProjectProfile.KERNEL_OS,
            "Freestanding RBIScript hooks and QEMU x86_64 COM1 serial workbench.",
            "0 MB VRAM · Optional QEMU bridge"),
        new TemplateCard("All-in-One Workstation", ProjectHub.ProjectProfile.ALL_IN_ONE,
            "Every workspace enabled: Code & AI, World & Hammer, Modeler, Quest Logic, and OS.",
            "Full 3D + Kernel workbench")
    };

    private WelcomeHubDialog() {}

    static void show(JFrame owner, Path currentProject, StudioTheme theme,
                     BiConsumer<ProjectHub.ProjectProfile, Path> onSelect) {
        JDialog dialog = new JDialog(owner, "EDX-Studio — Welcome & Project Template Hub", true);
        dialog.setLayout(new BorderLayout(12, 12));
        dialog.setSize(820, 540);
        dialog.setLocationRelativeTo(owner);

        JPanel header = new JPanel(new BorderLayout(4, 4));
        header.setBorder(BorderFactory.createEmptyBorder(14, 18, 6, 18));
        JLabel title = new JLabel("EDX-Studio v0.5.1 · Project Template Hub");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
        JLabel subtitle = new JLabel("Current workspace: " + currentProject + "  —  Choose a template or profile");
        header.add(title, BorderLayout.NORTH);
        header.add(subtitle, BorderLayout.SOUTH);

        JPanel grid = new JPanel(new GridLayout(0, 3, 12, 12));
        grid.setBorder(BorderFactory.createEmptyBorder(8, 18, 8, 18));
        for (TemplateCard card : CARDS) {
            JPanel cardPanel = new JPanel(new BorderLayout(6, 6));
            cardPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(StudioLookAndFeel.borderColor(theme)),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)
            ));
            JLabel cardTitle = new JLabel(card.title());
            cardTitle.setFont(cardTitle.getFont().deriveFont(Font.BOLD, 14f));
            JLabel body = new JLabel("<html><body style='width:200px'>" + card.summary() + "</body></html>");
            JLabel badge = new JLabel(card.gpuNote());
            badge.setFont(badge.getFont().deriveFont(Font.ITALIC, 11f));
            JButton launch = new JButton("Open Profile");
            launch.addActionListener(e -> {
                dialog.dispose();
                onSelect.accept(card.profile(), currentProject);
            });
            JPanel bottom = new JPanel(new BorderLayout(4, 4));
            bottom.add(badge, BorderLayout.NORTH);
            bottom.add(launch, BorderLayout.SOUTH);
            cardPanel.add(cardTitle, BorderLayout.NORTH);
            cardPanel.add(body, BorderLayout.CENTER);
            cardPanel.add(bottom, BorderLayout.SOUTH);
            grid.add(cardPanel);
        }

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 10));
        JButton openFolder = new JButton("Open Project Folder…");
        openFolder.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser(currentProject.toFile());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                dialog.dispose();
                onSelect.accept(null, chooser.getSelectedFile().toPath());
            }
        });
        JButton close = new JButton("Close");
        close.addActionListener(e -> dialog.dispose());
        footer.add(openFolder);
        footer.add(close);

        dialog.add(header, BorderLayout.NORTH);
        dialog.add(grid, BorderLayout.CENTER);
        dialog.add(footer, BorderLayout.SOUTH);
        StudioLookAndFeel.styleHierarchy(dialog.getContentPane(), theme);
        title.setForeground(Color.decode(theme.accent()));
        subtitle.setForeground(Color.decode(theme.orchid()));
        dialog.setVisible(true);
    }
}
