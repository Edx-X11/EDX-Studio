package xyz.etworks.studio.app;

import xyz.etworks.studio.core.FriendlyError;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.function.Consumer;

/**
 * Non-blocking E_DX Rose banner shown at the top of the window: what happened, why, and a
 * one-click fix. Technical details stay behind "Copy details" instead of a raw stack trace.
 */
final class ErrorBanner extends JPanel {
    private final JLabel title = new JLabel();
    private final JLabel body = new JLabel();
    private final JButton fix = new JButton();
    private final JButton details = new JButton("Copy details");
    private final JButton dismiss = new JButton("×");
    private final Consumer<String> fixHandler;
    private StudioTheme theme;
    private FriendlyError current;

    ErrorBanner(StudioTheme theme, Consumer<String> fixHandler) {
        super(new BorderLayout(12, 0));
        this.theme = theme;
        this.fixHandler = fixHandler == null ? ignored -> { } : fixHandler;
        setVisible(false);
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        JPanel text = new JPanel(new BorderLayout(0, 2));
        text.setOpaque(false);
        text.add(title, BorderLayout.NORTH);
        text.add(body, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.setOpaque(false);
        fix.addActionListener(e -> {
            FriendlyError error = current;
            hideBanner();
            if (error != null) this.fixHandler.accept(error.fixId());
        });
        details.setToolTipText("Copy the technical details to the clipboard for a bug report");
        details.addActionListener(e -> copyDetails());
        dismiss.setToolTipText("Dismiss (Esc)");
        dismiss.setFocusable(false);
        dismiss.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
        dismiss.addActionListener(e -> hideBanner());
        actions.add(fix);
        actions.add(details);
        actions.add(dismiss);
        add(text, BorderLayout.CENTER);
        add(actions, BorderLayout.EAST);
        getAccessibleContext().setAccessibleName("Problem notice");
        setTheme(theme);
    }

    void showError(FriendlyError error) {
        if (error == null) return;
        current = error;
        title.setText(error.title());
        String why = error.why().isBlank() ? "" : "<br><span style='opacity:.85'>" + escape(error.why()) + "</span>";
        body.setText("<html>" + escape(error.what()) + why + "</html>");
        fix.setText(error.fixLabel());
        fix.setVisible(error.hasFix());
        details.setVisible(!error.technical().isBlank());
        setVisible(true);
        revalidate();
        repaint();
        if (error.hasFix()) fix.requestFocusInWindow();
    }

    void hideBanner() {
        current = null;
        setVisible(false);
        revalidate();
    }

    FriendlyError current() { return current; }

    void setTheme(StudioTheme value) {
        theme = value;
        Color accent = Color.decode(value.accent());
        setBackground(Color.decode(value.surface()));
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 4, 1, 0, accent),
            BorderFactory.createEmptyBorder(8, 12, 8, 8)));
        StudioLookAndFeel.keepColor(title, accent);
        body.setForeground(Color.decode(value.text()));
        StudioLookAndFeel.styleHierarchy(fix, value);
        StudioLookAndFeel.styleHierarchy(details, value);
        StudioLookAndFeel.styleHierarchy(dismiss, value);
    }

    private void copyDetails() {
        FriendlyError error = current;
        if (error == null) return;
        String text = error.title() + "\n" + error.what() + "\n" + error.why() + "\n\n" + error.technical();
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            details.setText("Copied");
            Timer reset = new Timer(1500, e -> details.setText("Copy details"));
            reset.setRepeats(false);
            reset.start();
        } catch (IllegalStateException | HeadlessException unavailable) {
            details.setText("Clipboard busy");
        }
    }

    static String escape(String text) {
        return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
