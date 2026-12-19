package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.List;

/** Help → Quick Tour (F1): a four-step orientation plus a keyboard cheat sheet. */
final class QuickTourDialog {
    record Entry(String keys, String action) {}
    record Group(String title, List<Entry> entries) {}

    private QuickTourDialog() {}

    static List<Group> cheatSheet() {
        String m = Shortcuts.menuKeyName();
        return List.of(
            new Group("Everywhere", List.of(
                new Entry(Shortcuts.text(Shortcuts.menuShift(KeyEvent.VK_P)), "Command Palette: search every action"),
                new Entry(m + "+1 … " + m + "+5", "Switch workspace (Code, World, Modeler, Quest, Kernel)"),
                new Entry("F1", "This Quick Tour"),
                new Entry(Shortcuts.text(Shortcuts.menu(KeyEvent.VK_O)), "Open a script, crate or project folder"),
                new Entry("F6", "Hot-reload .rbis data and scenes from disk"))),
            new Group("Code & AI", List.of(
                new Entry(Shortcuts.text(Shortcuts.menu(KeyEvent.VK_N)), "New script from a starter"),
                new Entry(Shortcuts.text(Shortcuts.menu(KeyEvent.VK_S)), "Save · " + Shortcuts.text(Shortcuts.menuShift(KeyEvent.VK_S)) + " Save As"),
                new Entry(Shortcuts.text(Shortcuts.menu(KeyEvent.VK_W)), "Close tab (middle-click a tab works too)"),
                new Entry(Shortcuts.text(Shortcuts.menu(KeyEvent.VK_Z)) + " / " + Shortcuts.text(Shortcuts.menu(KeyEvent.VK_Y)), "Undo / redo"))),
            new Group("World & play", List.of(
                new Entry("F5", "Play-In-Editor start/stop"),
                new Entry("Shift+F5", "2-player split-screen playtest"),
                new Entry("Q", "Viewport quick-action menu"),
                new Entry("E", "Interact with the mobsi anvil while playing"),
                new Entry("Right-drag · Middle-drag · Wheel", "Orbit · pan · zoom the camera"),
                new Entry("WASD · Space · Shift", "Fly / walk · jump · sprint"))));
    }

    static void show(JFrame owner, StudioTheme theme) {
        JDialog dialog = new JDialog(owner, "Quick Tour", true);
        Color accent = Color.decode(theme.accent());
        Color orchid = Color.decode(theme.orchid());

        JPanel steps = new JPanel();
        steps.setLayout(new BoxLayout(steps, BoxLayout.Y_AXIS));
        steps.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 16));
        String[][] tour = {
            {"1  Pick a starting point", "File → Welcome Hub shows templates: Code Mode, 3D Voxel World, First Game, or open a&nbsp;.rbicrate."},
            {"2  Write RBIScript", "The Code & AI workspace has tabs, syntax colours, live diagnostics and an offline AI diff assistant."},
            {"3  Build the world", "Choose a 3D profile for the World & Hammer viewport. No GPU? It switches to the CPU preview by itself."},
            {"4  Play and share", "F5 plays, Shift+F5 tests two players, and File → Pack&nbsp;.rbicrate shares the whole project as one file."}
        };
        for (String[] step : tour) {
            JLabel heading = new JLabel(step[0]);
            heading.setFont(heading.getFont().deriveFont(Font.BOLD, 14f));
            StudioLookAndFeel.keepColor(heading, accent);
            JLabel body = new JLabel("<html><body style='width:250px'>" + step[1] + "</body></html>");
            heading.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.setAlignmentX(Component.LEFT_ALIGNMENT);
            steps.add(heading);
            steps.add(Box.createVerticalStrut(2));
            steps.add(body);
            steps.add(Box.createVerticalStrut(12));
        }

        JPanel sheet = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(2, 4, 2, 10);
        int row = 0;
        for (Group group : cheatSheet()) {
            JLabel heading = new JLabel(group.title());
            heading.setFont(heading.getFont().deriveFont(Font.BOLD, 13f));
            StudioLookAndFeel.keepColor(heading, orchid);
            c.gridx = 0; c.gridy = row++; c.gridwidth = 2; c.insets = new Insets(row == 1 ? 0 : 10, 4, 4, 10);
            sheet.add(heading, c);
            c.gridwidth = 1; c.insets = new Insets(2, 4, 2, 10);
            for (Entry entry : group.entries()) {
                JLabel keys = new JLabel(entry.keys());
                keys.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
                StudioLookAndFeel.keepColor(keys, accent);
                c.gridx = 0; c.gridy = row;
                sheet.add(keys, c);
                c.gridx = 1;
                sheet.add(new JLabel("<html><body style='width:300px'>" + entry.action() + "</body></html>"), c);
                row++;
            }
        }

        JLabel title = new JLabel("Quick Tour");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
        StudioLookAndFeel.keepColor(title, accent);
        title.setBorder(BorderFactory.createEmptyBorder(14, 18, 4, 18));

        JPanel body = new JPanel(new BorderLayout(18, 0));
        body.setBorder(BorderFactory.createEmptyBorder(8, 18, 8, 18));
        body.add(steps, BorderLayout.WEST);
        body.add(new JScrollPane(sheet), BorderLayout.CENTER);

        JButton close = new JButton("Got it");
        close.addActionListener(e -> dialog.dispose());
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 10));
        JLabel reopen = new JLabel("Reopen any time with F1 or Help → Quick Tour");
        StudioLookAndFeel.keepColor(reopen, orchid);
        footer.add(reopen);
        footer.add(close);

        JPanel root = new JPanel(new BorderLayout());
        root.add(title, BorderLayout.NORTH);
        root.add(body, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        StudioLookAndFeel.styleHierarchy(root, theme);
        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setSize(1000, 600);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }
}
