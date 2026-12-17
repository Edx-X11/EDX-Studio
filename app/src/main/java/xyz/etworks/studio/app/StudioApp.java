package xyz.etworks.studio.app;

import xyz.etworks.studio.core.ProjectHub;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;

public final class StudioApp {
    public static void main(String[] args) {
        if (contains(args, "--headless") || contains(args, "--server")) {
            System.out.println("[EDX-Studio] Headless/server mode: 3D viewport disabled");
            return;
        }
        ProjectHub.ProjectProfile profile = contains(args, "--code-only")
            ? ProjectHub.ProjectProfile.CODE_ONLY
            : ProjectHub.ProjectProfile.ALL_IN_ONE;
        Path projectPath = Path.of("templates/first-game");
        for (String arg : args) if (arg.startsWith("--project="))
            projectPath = Path.of(arg.substring("--project=".length()));
        var session = ProjectHub.openProject(projectPath.getFileName().toString(),
            projectPath, profile, true);

        if (GraphicsEnvironment.isHeadless()) {
            System.out.println("[EDX-Studio] Headless environment: " + session.projectName());
            return;
        }
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("EDX-Studio — " + session.projectName());
            frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
            frame.setSize(1600, 960);
            frame.setLocationRelativeTo(null);
            JPanel panel = new JPanel(new BorderLayout());
            panel.setBackground(Color.decode(session.theme().background()));
            JLabel title = new JLabel("EDX-Studio  " + session.profile());
            title.setForeground(Color.decode(session.theme().text()));
            title.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            panel.add(title, BorderLayout.NORTH);
            frame.setContentPane(panel);
            frame.setVisible(true);
        });
    }

    private static boolean contains(String[] args, String expected) {
        for (String arg : args) if (expected.equals(arg)) return true;
        return false;
    }
}
