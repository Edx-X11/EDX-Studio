package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.viewport.VulkanDeviceProbe;

import javax.swing.*;
import java.awt.*;

final class VulkanStatusPanel extends JPanel {
    private final JLabel status = new JLabel("Querying installed Vulkan 1.3 devices…", SwingConstants.CENTER);
    private final JLabel heading = new JLabel("Vulkan Device Capabilities", SwingConstants.CENTER);
    private final JPanel cards = new JPanel(new GridLayout(0, 1, 0, 8));
    private StudioTheme theme;

    VulkanStatusPanel(StudioTheme theme) {
        super(new BorderLayout(8, 8));
        this.theme = theme;
        setBackground(Color.decode(theme.background()));
        heading.setBorder(BorderFactory.createEmptyBorder(10, 10, 4, 10));
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 14f));
        heading.setForeground(Color.decode(theme.accent()));
        status.setForeground(Color.decode(theme.text()));
        add(heading, BorderLayout.NORTH);
        add(status, BorderLayout.CENTER);
        cards.setOpaque(true);
        cards.setBorder(BorderFactory.createEmptyBorder(8, 12, 12, 12));

        new SwingWorker<VulkanDeviceProbe.Result, Void>() {
            protected VulkanDeviceProbe.Result doInBackground() {
                if (xyz.etworks.studio.viewport.ViewportWidget.cpuPreviewRequested()) {
                    return VulkanDeviceProbe.Result.unavailable("skipped because CPU preview mode is on");
                }
                return new VulkanDeviceProbe().probe();
            }
            protected void done() {
                try {
                    VulkanDeviceProbe.Result result = get();
                    if (!result.available()) {
                        status.setText("Unavailable — " + result.error());
                    } else {
                        cards.removeAll();
                        for (var device : result.devices()) {
                            JPanel card = new JPanel(new GridLayout(0, 1, 2, 4));
                            card.setBackground(Color.decode(VulkanStatusPanel.this.theme.surface()));
                            card.setBorder(BorderFactory.createCompoundBorder(
                                BorderFactory.createLineBorder(StudioLookAndFeel.borderColor(VulkanStatusPanel.this.theme)),
                                BorderFactory.createEmptyBorder(12, 14, 12, 14)));
                            addLine(card, "GPU", device.name(), VulkanStatusPanel.this.theme.text());
                            addLine(card, "Driver", device.driverVersion(), VulkanStatusPanel.this.theme.text());
                            addLine(card, "Device type", device.deviceType(), VulkanStatusPanel.this.theme.text());
                            addLine(card, "Vulkan API", device.apiVersionString(), VulkanStatusPanel.this.theme.text());
                            addLine(card, "Hardware ray tracing",
                                device.rayTracingPipeline() ? "Supported" : "Not supported",
                                device.rayTracingPipeline() ? VulkanStatusPanel.this.theme.accent() : VulkanStatusPanel.this.theme.text());
                            cards.add(card);
                        }
                        remove(status);
                        JScrollPane scroll = new JScrollPane(cards);
                        add(scroll, BorderLayout.CENTER);
                        setTheme(VulkanStatusPanel.this.theme);
                        revalidate();
                        repaint();
                    }
                } catch (Exception ex) {
                    status.setText("Vulkan unavailable — " + escape(ex.getMessage()));
                }
            }
        }.execute();
    }

    void setTheme(StudioTheme value) {
        theme = value;
        setBackground(Color.decode(value.background()));
        cards.setBackground(Color.decode(value.background()));
        StudioLookAndFeel.styleHierarchy(this, value);
        heading.setForeground(Color.decode(value.accent()));
    }

    private static void addLine(JPanel card, String label, String value, String foreground) {
        JLabel row = new JLabel("<html><b>" + escape(label) + ":</b> " + escape(value) + "</html>");
        row.setForeground(Color.decode(foreground));
        card.add(row);
    }

    private static String escape(String s) {
        return s == null ? "Unknown error" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
