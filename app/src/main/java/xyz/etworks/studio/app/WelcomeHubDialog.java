package xyz.etworks.studio.app;

import xyz.etworks.studio.core.EnvironmentDoctor;
import xyz.etworks.studio.core.ProjectHub;
import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.core.StudioVersion;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.List;

/**
 * First-run Welcome / Template Hub: four plain-English starting points, recent projects and
 * a live Environment Doctor, all reachable by keyboard.
 */
final class WelcomeHubDialog {
    /** What the hub needs from the main window. */
    interface Host {
        StudioTheme theme();
        Path currentProject();
        List<Path> recentProjects();
        /** Switches profile and/or project; either argument may be null to keep the current one. */
        void choose(ProjectHub.ProjectProfile profile, Path project);
        /** Opens a folder, .rbicrate or single file the same way File → Open does. */
        void openPath(Path path);
        void openWithChooser();
        void createFromTemplate();
        EnvironmentDoctor.Inputs doctorInputs();
        void applyFix(String fixId);
        void showQuickTour();
        boolean showAtStartup();
        void setShowAtStartup(boolean value);
    }

    record Card(String title, String summary, String badge, String action, ProjectHub.ProjectProfile profile) {}

    /** The four primary cards, in display order. */
    static final List<Card> PRIMARY = List.of(
        new Card("Code & Scripting",
            "Write RBIScript with tabs, live diagnostics, .nbt/.rbinbt tools and the offline AI assistant.",
            "No GPU needed · 0 MB VRAM", "Start coding", ProjectHub.ProjectProfile.CODE_ONLY),
        new Card("3D Voxel World",
            "Build and play a Marshintine voxel world with sky, lighting and GI bakes. Press F5 to play.",
            "OpenGL 3.3 or CPU preview", "Open the world", ProjectHub.ProjectProfile.GAME_3D),
        new Card("First Game Template",
            "Copy the starter game (scene, data and scripts) into a new folder of your own and open it.",
            "Creates a new project", "Create project", ProjectHub.ProjectProfile.GAME_3D),
        new Card("Open Project / .rbicrate",
            "Open a project folder, or unpack a shared .rbicrate into your projects folder.",
            "Folders and .rbicrate files", "Open…", null));

    /** Secondary profiles for people who already know what they want. */
    static final List<Card> MORE = List.of(
        new Card("Voxel & Modding", "Cuboid modeler, 2D Texture Studio, Quest logic and crate packing.", "", "", ProjectHub.ProjectProfile.MODDING),
        new Card("Desktop App / UI", "RBIScript UI tooling and the data registry without 3D.", "", "", ProjectHub.ProjectProfile.APP_UI),
        new Card("Kernel & OS", "Freestanding RBIScript and the QEMU serial workbench.", "", "", ProjectHub.ProjectProfile.KERNEL_OS),
        new Card("All-in-One", "Every workspace at once (uses the GPU).", "", "", ProjectHub.ProjectProfile.ALL_IN_ONE));

    private WelcomeHubDialog() {}

    static void show(JFrame owner, Host host) {
        StudioTheme theme = host.theme();
        Color accent = Color.decode(theme.accent());
        Color orchid = Color.decode(theme.orchid());
        JDialog dialog = new JDialog(owner, "Welcome to EDX-Studio", true);

        // Header
        JLabel logo = new JLabel(new ImageIcon(new StudioIconGenerator().render(48)));
        JLabel title = StudioLookAndFeel.keepColor(new JLabel("Welcome to EDX-Studio"), accent);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));
        JLabel subtitle = StudioLookAndFeel.keepColor(new JLabel("What would you like to make today?   ·   v" + StudioVersion.current()), orchid);
        JPanel titles = new JPanel(new GridLayout(2, 1));
        titles.setOpaque(false);
        titles.add(title);
        titles.add(subtitle);
        JPanel header = new JPanel(new BorderLayout(14, 0));
        header.setBorder(BorderFactory.createEmptyBorder(16, 20, 8, 20));
        header.add(logo, BorderLayout.WEST);
        header.add(titles, BorderLayout.CENTER);

        // Primary cards
        JPanel cards = new JPanel(new GridLayout(2, 2, 12, 12));
        cards.setOpaque(false);
        for (int i = 0; i < PRIMARY.size(); i++) {
            Card card = PRIMARY.get(i);
            int index = i;
            cards.add(cardPanel(card, theme, i + 1, () -> {
                dialog.dispose();
                switch (index) {
                    case 0, 1 -> host.choose(card.profile(), null);
                    case 2 -> host.createFromTemplate();
                    default -> host.openWithChooser();
                }
            }));
        }
        JPanel more = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        more.setOpaque(false);
        more.add(StudioLookAndFeel.keepColor(new JLabel("More workspaces:"), orchid));
        for (Card card : MORE) {
            JButton button = new JButton(card.title());
            button.setToolTipText(card.summary());
            button.addActionListener(e -> {
                dialog.dispose();
                host.choose(card.profile(), null);
            });
            more.add(button);
        }
        JPanel left = new JPanel(new BorderLayout(0, 10));
        left.setOpaque(false);
        left.add(cards, BorderLayout.CENTER);
        left.add(more, BorderLayout.SOUTH);

        // Recent projects + doctor
        DefaultListModel<Path> recentModel = new DefaultListModel<>();
        for (Path p : host.recentProjects()) recentModel.addElement(p);
        JList<Path> recent = new JList<>(recentModel);
        recent.setVisibleRowCount(5);
        recent.getAccessibleContext().setAccessibleName("Recent projects");
        recent.setCellRenderer((list, value, index, selected, focus) -> {
            String name = value.getFileName() == null ? value.toString() : value.getFileName().toString();
            JLabel label = new JLabel("<html><b>" + ErrorBanner.escape(name) + "</b><br><span style='font-size:90%'>"
                + ErrorBanner.escape(value.toString()) + "</span></html>");
            label.setOpaque(true);
            label.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
            label.setBackground(selected ? accent : Color.decode(theme.surface()));
            label.setForeground(selected ? Color.decode(theme.background()) : Color.decode(theme.text()));
            label.setToolTipText(value.toString());
            return label;
        });
        Runnable openRecent = () -> {
            Path chosen = recent.getSelectedValue();
            if (chosen == null) return;
            dialog.dispose();
            host.choose(null, chosen);
        };
        recent.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) openRecent.run(); }
        });
        recent.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "open-recent");
        recent.getActionMap().put("open-recent", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { openRecent.run(); }
        });
        JLabel recentHeading = StudioLookAndFeel.keepColor(new JLabel("Recent projects"), orchid);
        recentHeading.setFont(recentHeading.getFont().deriveFont(Font.BOLD, 14f));
        JComponent recentBody = recentModel.isEmpty()
            ? new JLabel("<html>Nothing yet. Projects you open appear here.<br>Current: "
                + ErrorBanner.escape(String.valueOf(host.currentProject())) + "</html>")
            : new JScrollPane(recent);
        JPanel recentPanel = new JPanel(new BorderLayout(0, 6));
        recentPanel.setOpaque(false);
        recentPanel.add(recentHeading, BorderLayout.NORTH);
        recentPanel.add(recentBody, BorderLayout.CENTER);

        EnvironmentDoctorPanel doctor = new EnvironmentDoctorPanel(theme, host::doctorInputs, fixId -> {
            dialog.dispose();
            host.applyFix(fixId);
        });
        JPanel right = new JPanel(new GridLayout(2, 1, 0, 12));
        right.setOpaque(false);
        right.setPreferredSize(new Dimension(330, 420));
        right.add(recentPanel);
        right.add(doctor);

        JPanel body = new JPanel(new BorderLayout(16, 0));
        body.setBorder(BorderFactory.createEmptyBorder(6, 20, 6, 20));
        body.add(left, BorderLayout.CENTER);
        body.add(right, BorderLayout.EAST);

        // Footer
        JCheckBox atStartup = new JCheckBox("Show this hub when EDX-Studio starts", host.showAtStartup());
        atStartup.addActionListener(e -> host.setShowAtStartup(atStartup.isSelected()));
        JButton tour = new JButton("Quick Tour (F1)");
        tour.setToolTipText("A one-page guide to workspaces and shortcuts");
        tour.addActionListener(e -> {
            dialog.dispose();
            host.showQuickTour();
        });
        JButton close = new JButton("Close");
        close.setToolTipText("Keep working on " + host.currentProject());
        close.addActionListener(e -> dialog.dispose());
        JPanel footer = new JPanel(new BorderLayout());
        footer.setBorder(BorderFactory.createEmptyBorder(6, 16, 10, 16));
        footer.add(atStartup, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(tour);
        buttons.add(close);
        footer.add(buttons, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout());
        root.add(header, BorderLayout.NORTH);
        root.add(body, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        StudioLookAndFeel.styleHierarchy(root, theme);
        dialog.setContentPane(root);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setSize(1060, 640);
        dialog.setMinimumSize(new Dimension(860, 560));
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    private static JComponent cardPanel(Card card, StudioTheme theme, int number, Runnable action) {
        Color accent = Color.decode(theme.accent());
        JPanel panel = new JPanel(new BorderLayout(6, 8));
        panel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(StudioLookAndFeel.borderColor(theme)),
            BorderFactory.createEmptyBorder(14, 16, 14, 16)));
        JLabel title = StudioLookAndFeel.keepColor(new JLabel(card.title()), accent);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 16f));
        JLabel summary = new JLabel("<html><body style='width:220px'>" + ErrorBanner.escape(card.summary()) + "</body></html>");
        JLabel badge = StudioLookAndFeel.keepColor(new JLabel(card.badge()), Color.decode(theme.orchid()));
        badge.setFont(badge.getFont().deriveFont(Font.ITALIC, 11f));
        JButton go = new JButton(card.action());
        go.setMnemonic(KeyEvent.VK_0 + number);
        go.setToolTipText(card.summary() + "  (Alt+" + number + ")");
        go.getAccessibleContext().setAccessibleName(card.title() + ": " + card.action());
        go.addActionListener(e -> action.run());
        JPanel bottom = new JPanel(new BorderLayout(6, 0));
        bottom.setOpaque(false);
        bottom.add(badge, BorderLayout.CENTER);
        bottom.add(go, BorderLayout.EAST);
        JPanel text = new JPanel(new BorderLayout(0, 8));
        text.setOpaque(false);
        text.add(title, BorderLayout.NORTH);
        text.add(summary, BorderLayout.CENTER);
        panel.add(text, BorderLayout.NORTH);
        panel.add(bottom, BorderLayout.SOUTH);
        panel.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) action.run(); }
            @Override public void mouseEntered(MouseEvent e) {
                panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(accent, 2),
                    BorderFactory.createEmptyBorder(13, 15, 13, 15)));
            }
            @Override public void mouseExited(MouseEvent e) {
                panel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(StudioLookAndFeel.borderColor(theme)),
                    BorderFactory.createEmptyBorder(14, 16, 14, 16)));
            }
        });
        return panel;
    }
}
