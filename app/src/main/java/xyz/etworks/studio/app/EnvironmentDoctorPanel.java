package xyz.etworks.studio.app;

import xyz.etworks.studio.core.EnvironmentDoctor;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import java.awt.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Live Environment Doctor list with a one-click fix button next to anything that needs one. */
final class EnvironmentDoctorPanel extends JPanel {
    private final Supplier<EnvironmentDoctor.Inputs> inputs;
    private final Consumer<String> fixHandler;
    private final JPanel rows = new JPanel(new GridBagLayout());
    private final JLabel summary = new JLabel("Checking this computer…");
    private StudioTheme theme;
    private EnvironmentDoctor.Report lastReport;
    private int detailWidth = 220;

    /** Width in pixels the detail text wraps at (the hub column is narrower than the dialog). */
    EnvironmentDoctorPanel withDetailWidth(int pixels) {
        detailWidth = pixels;
        if (lastReport != null) show(lastReport);
        return this;
    }

    EnvironmentDoctorPanel(StudioTheme theme, Supplier<EnvironmentDoctor.Inputs> inputs, Consumer<String> fixHandler) {
        super(new BorderLayout(0, 6));
        this.theme = theme;
        this.inputs = inputs;
        this.fixHandler = fixHandler == null ? ignored -> { } : fixHandler;
        JLabel heading = StudioLookAndFeel.keepColor(new JLabel("Environment Doctor"), Color.decode(theme.orchid()));
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 14f));
        JButton recheck = new JButton("Re-check");
        recheck.setToolTipText("Run every check again (for example after installing RBIScript)");
        recheck.addActionListener(e -> refresh());
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(heading, BorderLayout.WEST);
        top.add(recheck, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        rows.setOpaque(false);
        JScrollPane scroll = new JScrollPane(rows);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);
        add(summary, BorderLayout.SOUTH);
        StudioLookAndFeel.styleHierarchy(this, theme);
        refresh();
    }

    EnvironmentDoctor.Report lastReport() { return lastReport; }

    void refresh() {
        summary.setText("Checking this computer…");
        EnvironmentDoctor.Inputs snapshot = inputs.get(); // read UI state on the EDT
        new SwingWorker<EnvironmentDoctor.Report, Void>() {
            @Override protected EnvironmentDoctor.Report doInBackground() {
                return new EnvironmentDoctor().examine(snapshot);
            }
            @Override protected void done() {
                try {
                    show(get());
                } catch (Exception failure) {
                    summary.setText("Could not finish the checks: " + failure.getMessage());
                }
            }
        }.execute();
    }

    private void show(EnvironmentDoctor.Report report) {
        lastReport = report;
        rows.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = new Insets(3, 2, 3, 6);
        for (EnvironmentDoctor.Check check : report.checks()) {
            JLabel dot = StudioLookAndFeel.keepColor(new JLabel("●"), statusColor(check.status()));
            dot.setToolTipText(check.status().name());
            dot.getAccessibleContext().setAccessibleName(check.status().name());
            JLabel text = new JLabel("<html><body style='width:" + detailWidth + "px'><b>" + ErrorBanner.escape(check.name())
                + "</b><br>" + ErrorBanner.escape(check.detail()) + "</body></html>");
            c.gridx = 0; c.weightx = 0; c.fill = GridBagConstraints.NONE;
            rows.add(dot, c);
            c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
            rows.add(text, c);
            c.gridx = 2; c.weightx = 0; c.fill = GridBagConstraints.NONE;
            if (check.hasFix()) {
                JButton fix = new JButton(check.fixLabel());
                fix.addActionListener(e -> fixHandler.accept(check.fixId()));
                rows.add(fix, c);
            } else {
                rows.add(Box.createHorizontalStrut(1), c);
            }
            c.gridy++;
        }
        c.gridx = 0; c.weighty = 1; c.gridwidth = 3;
        rows.add(Box.createVerticalGlue(), c);
        summary.setText(report.summary());
        StudioLookAndFeel.keepColor(summary, report.healthy() ? Color.decode(theme.text()) : Color.decode(theme.accent()));
        StudioLookAndFeel.styleHierarchy(rows, theme);
        rows.revalidate();
        rows.repaint();
    }

    static Color statusColor(EnvironmentDoctor.Status status) {
        return switch (status) {
            case OK -> new Color(0x63, 0xC9, 0x87);
            case INFO -> new Color(0xC0, 0x84, 0xFC);
            case WARNING -> new Color(0xF5, 0xB8, 0x6B);
            case PROBLEM -> new Color(0xEF, 0x6A, 0x74);
        };
    }

    /** Help → Environment Doctor as a stand-alone dialog. */
    static void showDialog(JFrame owner, StudioTheme theme, Supplier<EnvironmentDoctor.Inputs> inputs, Consumer<String> fixHandler) {
        JDialog dialog = new JDialog(owner, "Environment Doctor", true);
        EnvironmentDoctorPanel panel = new EnvironmentDoctorPanel(theme, inputs, fixId -> {
            dialog.dispose();
            fixHandler.accept(fixId);
        });
        panel.withDetailWidth(420);
        panel.setBorder(BorderFactory.createEmptyBorder(14, 16, 10, 16));
        JButton copy = new JButton("Copy report");
        copy.setToolTipText("Copy a text report to paste into a bug report or chat");
        copy.addActionListener(e -> {
            if (panel.lastReport() == null) return;
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(panel.lastReport().toText()), null);
                copy.setText("Copied");
            } catch (IllegalStateException busy) {
                copy.setText("Clipboard busy");
            }
        });
        JButton close = new JButton("Close");
        close.addActionListener(e -> dialog.dispose());
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 8));
        footer.add(copy);
        footer.add(close);
        JPanel root = new JPanel(new BorderLayout());
        root.add(panel, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        StudioLookAndFeel.styleHierarchy(root, theme);
        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(close);
        dialog.setSize(640, 520);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }
}
