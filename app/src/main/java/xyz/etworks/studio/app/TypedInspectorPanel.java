package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Right Inspector combining typed X/Y/Z color-coded numeric spinners, visual color pickers,
 * and editable component rows.
 */
final class TypedInspectorPanel extends JPanel {
    private static final Color AXIS_X = new Color(0xEF, 0x6A, 0x74);
    private static final Color AXIS_Y = new Color(0x63, 0xC9, 0x87);
    private static final Color AXIS_Z = new Color(0x69, 0xA9, 0xF5);

    private final JLabel title = new JLabel("Inspector");
    private final JPanel typedControls = new JPanel();
    private final DefaultTableModel tableModel;
    private final JTable table;
    private final BiConsumer<String, String> propertyChanged;
    private final Runnable addComponentAction;
    private StudioTheme theme;
    private boolean updating;

    TypedInspectorPanel(StudioTheme theme, DefaultTableModel tableModel, JTable table,
                        BiConsumer<String, String> propertyChanged, Runnable addComponentAction) {
        super(new BorderLayout(4, 8));
        this.theme = theme;
        this.tableModel = tableModel;
        this.table = table;
        this.propertyChanged = propertyChanged;
        this.addComponentAction = addComponentAction;
        setPreferredSize(new Dimension(320, 600));

        title.setBorder(BorderFactory.createEmptyBorder(10, 10, 4, 10));
        title.setFont(title.getFont().deriveFont(Font.BOLD, 13f));
        add(title, BorderLayout.NORTH);

        typedControls.setLayout(new BoxLayout(typedControls, BoxLayout.Y_AXIS));
        typedControls.setBorder(BorderFactory.createEmptyBorder(4, 8, 8, 8));

        table.setFillsViewportHeight(true);
        table.setRowHeight(24);
        JScrollPane tableScroll = new JScrollPane(table);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(typedControls), tableScroll);
        split.setResizeWeight(0.45);
        split.setDividerLocation(210);
        add(split, BorderLayout.CENTER);

        JButton add = new JButton("+ Add Component");
        add.addActionListener(e -> this.addComponentAction.run());
        add(add, BorderLayout.SOUTH);
        setTheme(theme);
    }

    void setEntityTitle(String text) {
        title.setText(text);
    }

    void setProperties(Map<String, Object> properties) {
        updating = true;
        try {
            typedControls.removeAll();
            for (var entry : properties.entrySet()) {
                String key = entry.getKey();
                String raw = String.valueOf(entry.getValue());
                double[] vec = parseVec3(raw);
                if (vec != null) {
                    typedControls.add(vec3Row(key, vec));
                } else if (isColorKeyOrHex(key, raw)) {
                    typedControls.add(colorRow(key, raw));
                } else if (isBoolean(raw)) {
                    typedControls.add(booleanRow(key, Boolean.parseBoolean(raw)));
                } else if (isNumber(raw)) {
                    typedControls.add(numberRow(key, Double.parseDouble(raw)));
                }
            }
            StudioLookAndFeel.styleHierarchy(typedControls, theme);
            typedControls.revalidate();
            typedControls.repaint();
        } finally {
            updating = false;
        }
    }

    void setTheme(StudioTheme value) {
        theme = value;
        StudioLookAndFeel.styleHierarchy(this, value);
        title.setForeground(Color.decode(value.accent()));
    }

    private JPanel vec3Row(String key, double[] vec) {
        JPanel box = new JPanel(new BorderLayout(4, 3));
        box.setBorder(BorderFactory.createEmptyBorder(3, 2, 5, 2));
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
        JLabel label = new JLabel(key);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 11f));
        box.add(label, BorderLayout.NORTH);

        JPanel row = new JPanel(new GridLayout(1, 3, 4, 0));
        JSpinner sx = axisSpinner(vec[0]);
        JSpinner sy = axisSpinner(vec[1]);
        JSpinner sz = axisSpinner(vec[2]);
        Runnable commit = () -> {
            if (updating) return;
            String formatted = String.format(java.util.Locale.ROOT, "%.2f, %.2f, %.2f",
                ((Number) sx.getValue()).doubleValue(),
                ((Number) sy.getValue()).doubleValue(),
                ((Number) sz.getValue()).doubleValue());
            updateTableAndNotify(key, formatted);
        };
        sx.addChangeListener(e -> commit.run());
        sy.addChangeListener(e -> commit.run());
        sz.addChangeListener(e -> commit.run());
        row.add(axisCell("X", AXIS_X, sx));
        row.add(axisCell("Y", AXIS_Y, sy));
        row.add(axisCell("Z", AXIS_Z, sz));
        box.add(row, BorderLayout.CENTER);
        return box;
    }

    private JPanel axisCell(String axis, Color color, JSpinner spinner) {
        JPanel p = new JPanel(new BorderLayout(2, 0));
        JLabel tag = new JLabel(" " + axis + " ");
        tag.setOpaque(true);
        tag.setBackground(color);
        tag.setForeground(Color.BLACK);
        tag.setFont(tag.getFont().deriveFont(Font.BOLD, 11f));
        p.add(tag, BorderLayout.WEST);
        p.add(spinner, BorderLayout.CENTER);
        return p;
    }

    private JSpinner axisSpinner(double initial) {
        return new JSpinner(new SpinnerNumberModel(initial, -10000.0, 10000.0, 0.5));
    }

    private JPanel colorRow(String key, String hex) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setBorder(BorderFactory.createEmptyBorder(4, 2, 4, 2));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        row.add(new JLabel(key), BorderLayout.WEST);
        Color initial = parseColor(hex);
        JButton swatch = new JButton(hex);
        swatch.setBackground(initial);
        swatch.setForeground(luminance(initial) > 0.5 ? Color.BLACK : Color.WHITE);
        swatch.addActionListener(e -> {
            Color chosen = JColorChooser.showDialog(this, "Pick " + key, swatch.getBackground());
            if (chosen != null) {
                String nextHex = String.format("#%02X%02X%02X", chosen.getRed(), chosen.getGreen(), chosen.getBlue());
                swatch.setText(nextHex);
                swatch.setBackground(chosen);
                swatch.setForeground(luminance(chosen) > 0.5 ? Color.BLACK : Color.WHITE);
                updateTableAndNotify(key, nextHex);
            }
        });
        row.add(swatch, BorderLayout.EAST);
        return row;
    }

    private JPanel booleanRow(String key, boolean value) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setBorder(BorderFactory.createEmptyBorder(3, 2, 3, 2));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        JCheckBox box = new JCheckBox(key, value);
        box.addActionListener(e -> {
            if (!updating) updateTableAndNotify(key, Boolean.toString(box.isSelected()));
        });
        row.add(box, BorderLayout.WEST);
        return row;
    }

    private JPanel numberRow(String key, double value) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setBorder(BorderFactory.createEmptyBorder(3, 2, 3, 2));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        row.add(new JLabel(key), BorderLayout.WEST);
        JSpinner spinner = new JSpinner(new SpinnerNumberModel(value, -1_000_000.0, 1_000_000.0, 1.0));
        spinner.addChangeListener(e -> {
            if (!updating) updateTableAndNotify(key, String.valueOf(spinner.getValue()));
        });
        row.add(spinner, BorderLayout.EAST);
        return row;
    }

    private void updateTableAndNotify(String key, String value) {
        for (int row = 0; row < tableModel.getRowCount(); row++) {
            if (key.equals(String.valueOf(tableModel.getValueAt(row, 0)))) {
                tableModel.setValueAt(value, row, 1);
                break;
            }
        }
        propertyChanged.accept(key, value);
    }

    private static double[] parseVec3(String raw) {
        String[] parts = raw.split(",");
        if (parts.length != 3) return null;
        try {
            return new double[]{
                Double.parseDouble(parts[0].trim()),
                Double.parseDouble(parts[1].trim()),
                Double.parseDouble(parts[2].trim())
            };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isColorKeyOrHex(String key, String raw) {
        return raw.matches("#[0-9a-fA-F]{6}") || key.toLowerCase(java.util.Locale.ROOT).contains("color");
    }

    private static boolean isBoolean(String raw) {
        return raw.equalsIgnoreCase("true") || raw.equalsIgnoreCase("false");
    }

    private static boolean isNumber(String raw) {
        try { Double.parseDouble(raw); return true; } catch (NumberFormatException e) { return false; }
    }

    private static Color parseColor(String hex) {
        try { return Color.decode(hex); } catch (NumberFormatException e) { return new Color(0xF4, 0x72, 0xB6); }
    }

    private static double luminance(Color c) {
        return (0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue()) / 255.0;
    }
}
