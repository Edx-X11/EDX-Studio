package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.viewport.VulkanDeviceProbe;
import javax.swing.*;
import java.awt.*;

final class VulkanStatusPanel extends JPanel {
    VulkanStatusPanel(StudioTheme theme) {
        super(new BorderLayout(8,8)); setBackground(Color.decode(theme.surface()));
        JLabel status = new JLabel("Querying Vulkan 1.3 devices…", SwingConstants.CENTER);
        status.setForeground(Color.decode(theme.text())); add(status, BorderLayout.CENTER);
        JLabel heading = new JLabel("Vulkan device capabilities", SwingConstants.CENTER);
        heading.setForeground(Color.decode(theme.accent())); add(heading, BorderLayout.NORTH);
        new SwingWorker<VulkanDeviceProbe.Result, Void>() {
            protected VulkanDeviceProbe.Result doInBackground() { return new VulkanDeviceProbe().probe(); }
            protected void done() {
                try {
                    VulkanDeviceProbe.Result result = get();
                    if (!result.available()) status.setText("Unavailable — " + result.error());
                    else {
                        StringBuilder rows = new StringBuilder("<html><center>");
                        for (var device : result.devices()) rows.append("<b>").append(escape(device.name())).append("</b> — Vulkan ")
                            .append(device.apiVersionString()).append(" — Hardware ray tracing: ")
                            .append(device.rayTracingPipeline() ? "supported" : "not supported").append("<br>");
                        status.setText(rows.append("</center></html>").toString());
                    }
                } catch (Exception ex) { status.setText("Vulkan unavailable — " + escape(ex.getMessage())); }
            }
        }.execute();
    }
    private static String escape(String s) { return s == null ? "Unknown error" : s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;"); }
}
