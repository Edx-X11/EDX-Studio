package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;
import xyz.etworks.studio.viewport.BakeryLightmapper;

import javax.swing.*;
import java.awt.*;

/** Dark E_DX Rose modal dialog for Bakery GI lightmapping presets and parameters. */
final class BakeryBakeDialog {
    private BakeryBakeDialog() {}

    static BakeryLightmapper.Settings show(JFrame owner, StudioTheme theme) {
        JDialog dialog = new JDialog(owner, "Bakery GI Lightmapper", true);
        dialog.setLayout(new BorderLayout(10, 10));
        dialog.setSize(460, 420);
        dialog.setLocationRelativeTo(owner);

        JComboBox<BakeryLightmapper.Preset> presetBox = new JComboBox<>(BakeryLightmapper.Preset.values());
        presetBox.setSelectedItem(BakeryLightmapper.Preset.HIGH);

        Integer[] resolutions = {512, 1024, 2048, 4096};
        JComboBox<Integer> resolutionBox = new JComboBox<>(resolutions);
        resolutionBox.setSelectedItem(1024);

        JSpinner bounces = new JSpinner(new SpinnerNumberModel(2, 0, 8, 1));
        JSpinner samples = new JSpinner(new SpinnerNumberModel(64, 1, 4096, 16));
        JSpinner padding = new JSpinner(new SpinnerNumberModel(4, 0, 64, 1));
        JComboBox<BakeryLightmapper.LightMode> lightModeBox = new JComboBox<>(BakeryLightmapper.LightMode.values());
        lightModeBox.setSelectedItem(BakeryLightmapper.LightMode.DOMINANT_DIR);
        JCheckBox roseBounce = new JCheckBox("Emissive Rose Crystal Bounce Light", true);
        JCheckBox probes = new JCheckBox("Generate SH L1 Light Probes", true);
        JCheckBox denoise = new JCheckBox("Edge-Aware Bilateral Denoise", true);

        presetBox.addActionListener(e -> {
            BakeryLightmapper.Preset p = (BakeryLightmapper.Preset) presetBox.getSelectedItem();
            if (p == null) return;
            resolutionBox.setSelectedItem(p.resolution);
            bounces.setValue(p.bounces);
            samples.setValue(p.samples);
            padding.setValue(p.chartPadding);
            lightModeBox.setSelectedItem(p.lightMode);
            probes.setSelected(p.generateProbes);
            denoise.setSelected(p.denoise);
        });

        JLabel header = new JLabel("Configure CPU GI Atlas, Rose Crystal Radiance & SH Probes");
        header.setBorder(BorderFactory.createEmptyBorder(12, 14, 4, 14));
        header.setForeground(Color.decode(theme.accent()));

        JPanel form = new JPanel(new GridLayout(0, 2, 10, 8));
        form.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        form.add(new JLabel("Quality Preset")); form.add(presetBox);
        form.add(new JLabel("Atlas Resolution")); form.add(resolutionBox);
        form.add(new JLabel("Directional Mode")); form.add(lightModeBox);
        form.add(new JLabel("Bounce Count")); form.add(bounces);
        form.add(new JLabel("Samples / Texel")); form.add(samples);
        form.add(new JLabel("Chart Padding (px)")); form.add(padding);
        form.add(roseBounce); form.add(probes);
        form.add(denoise); form.add(new JLabel());

        final BakeryLightmapper.Settings[] result = {null};
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dialog.dispose());
        JButton start = new JButton("Bake Lightmaps");
        start.addActionListener(e -> {
            result[0] = new BakeryLightmapper.Settings(
                (Integer) resolutionBox.getSelectedItem(),
                (Integer) bounces.getValue(),
                (Integer) samples.getValue(),
                probes.isSelected(),
                denoise.isSelected(),
                (Integer) padding.getValue(),
                (BakeryLightmapper.LightMode) lightModeBox.getSelectedItem(),
                roseBounce.isSelected(),
                (BakeryLightmapper.Preset) presetBox.getSelectedItem()
            );
            dialog.dispose();
        });
        footer.add(cancel);
        footer.add(start);

        dialog.add(header, BorderLayout.NORTH);
        dialog.add(form, BorderLayout.CENTER);
        dialog.add(footer, BorderLayout.SOUTH);
        StudioLookAndFeel.styleHierarchy(dialog.getContentPane(), theme);
        header.setForeground(Color.decode(theme.accent()));
        dialog.setVisible(true);
        return result[0];
    }
}
