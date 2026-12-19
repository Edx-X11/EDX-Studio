package xyz.etworks.studio.app;

import xyz.etworks.studio.core.FriendlyError;
import xyz.etworks.studio.core.OsPlatform;
import xyz.etworks.studio.core.StudioPaths;
import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.core.StudioVersion;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Last line of defence: an uncaught exception is written to the logs folder and explained in
 * a friendly dialog instead of disappearing into a console nobody sees (Windows and macOS
 * launchers have no console).
 */
final class CrashReporter {
    private static volatile long lastShown;

    private CrashReporter() {}

    static void install() {
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> report(thread.getName(), failure));
    }

    static void report(String threadName, Throwable failure) {
        Path log = writeLog(threadName, failure);
        System.err.println("[EDX-Studio] Unexpected error on " + threadName + ": " + failure
            + (log == null ? "" : " (details in " + log + ")"));
        if (GraphicsEnvironment.isHeadless()) return;
        long now = System.currentTimeMillis();
        if (now - lastShown < 4000) return;
        lastShown = now;
        FriendlyError error = FriendlyError.from("keep going after an unexpected error", failure);
        Runnable show = () -> showDialog(error, log);
        if (SwingUtilities.isEventDispatchThread()) show.run();
        else SwingUtilities.invokeLater(show);
    }

    static Path writeLog(String threadName, Throwable failure) {
        try {
            Path dir = StudioPaths.current().logsDir();
            Files.createDirectories(dir);
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            Path file = dir.resolve("crash-" + stamp + ".log");
            String text = StudioVersion.label() + " on " + OsPlatform.current().describe()
                + ", Java " + Runtime.version() + "\nThread: " + threadName + "\n\n"
                + FriendlyError.from("", failure).technical();
            Files.writeString(file, text, StandardCharsets.UTF_8);
            return file;
        } catch (IOException | RuntimeException unwritable) {
            return null;
        }
    }

    private static void showDialog(FriendlyError error, Path log) {
        StudioTheme theme = StudioTheme.ROSE_DARK;
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        JLabel title = new JLabel(error.title());
        title.setFont(title.getFont().deriveFont(Font.BOLD, 15f));
        title.setForeground(Color.decode(theme.accent()));
        JLabel body = new JLabel("<html><body style='width:380px'>" + ErrorBanner.escape(error.what())
            + "<br><br>" + ErrorBanner.escape(error.why())
            + "<br><br>Your open scripts are still in memory: save them with " + Shortcuts.menuKeyName() + "+S."
            + (log == null ? "" : "<br><br>Details were saved to " + ErrorBanner.escape(log.toString()))
            + "</body></html>");
        panel.add(title, BorderLayout.NORTH);
        panel.add(body, BorderLayout.CENTER);
        StudioLookAndFeel.styleHierarchy(panel, theme);
        Object[] options = log == null ? new Object[] {"Copy details", "Continue"} : new Object[] {"Copy details", "Open log folder", "Continue"};
        int choice = JOptionPane.showOptionDialog(null, panel, "EDX-Studio", JOptionPane.DEFAULT_OPTION,
            JOptionPane.PLAIN_MESSAGE, null, options, options[options.length - 1]);
        if (choice == 0) {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(error.technical()), null);
            } catch (IllegalStateException ignored) { }
        } else if (choice == 1 && log != null) {
            DesktopActions.open(log.getParent());
        }
    }
}
