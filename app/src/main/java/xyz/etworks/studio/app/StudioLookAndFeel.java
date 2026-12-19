package xyz.etworks.studio.app;

import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.tree.DefaultTreeCellRenderer;
import java.awt.*;

/** Global Swing defaults and custom UI delegates applied before any application window is constructed. */
final class StudioLookAndFeel {
    private static final Color BORDER_DARK = new Color(0x3A2C47);
    private static final Color BORDER_LIGHT = new Color(0xE8D5DF);
    private static boolean lnfInitialized;

    private StudioLookAndFeel() {}

    static void apply(StudioTheme theme) {
        if (!lnfInitialized) {
            lnfInitialized = true;
            try {
                UIManager.put("swing.boldMetal", Boolean.FALSE);
                UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
            } catch (Exception ignored) { }
        }
        Color background = color(theme.background());
        Color surface = color(theme.surface());
        Color foreground = color(theme.text());
        Color accent = color(theme.accent());
        Color orchid = color(theme.orchid());
        Color border = borderColor(theme);

        UIManager.put("Panel.background", ui(background));
        UIManager.put("Panel.foreground", ui(foreground));
        UIManager.put("Viewport.background", ui(background));
        UIManager.put("Viewport.foreground", ui(foreground));
        UIManager.put("ScrollPane.background", ui(background));
        UIManager.put("ScrollPane.foreground", ui(foreground));
        UIManager.put("ScrollPane.border", BorderFactory.createLineBorder(border));
        UIManager.put("Label.foreground", ui(foreground));
        UIManager.put("Label.background", ui(background));

        UIManager.put("TextField.background", ui(surface));
        UIManager.put("TextField.foreground", ui(foreground));
        UIManager.put("TextField.caretForeground", ui(accent));
        UIManager.put("TextField.selectionBackground", ui(orchid));
        UIManager.put("TextField.selectionForeground", ui(foreground));
        UIManager.put("TextField.border", BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(border), BorderFactory.createEmptyBorder(3, 6, 3, 6)));

        UIManager.put("TextArea.background", ui(background));
        UIManager.put("TextArea.foreground", ui(foreground));
        UIManager.put("TextArea.caretForeground", ui(accent));
        UIManager.put("TextArea.selectionBackground", ui(surface));
        UIManager.put("TextArea.selectionForeground", ui(foreground));

        UIManager.put("TextPane.background", ui(background));
        UIManager.put("TextPane.foreground", ui(foreground));
        UIManager.put("TextPane.caretForeground", ui(accent));

        UIManager.put("ComboBox.background", ui(surface));
        UIManager.put("ComboBox.foreground", ui(foreground));
        UIManager.put("ComboBox.selectionBackground", ui(accent));
        UIManager.put("ComboBox.selectionForeground", ui(background));
        UIManager.put("ComboBox.buttonBackground", ui(surface));
        UIManager.put("ComboBox.buttonShadow", ui(border));
        UIManager.put("ComboBox.buttonHighlight", ui(border));

        UIManager.put("Button.background", ui(surface));
        UIManager.put("Button.foreground", ui(foreground));
        UIManager.put("Button.select", ui(orchid));
        UIManager.put("Button.focus", ui(accent));
        UIManager.put("Button.border", BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(border), BorderFactory.createEmptyBorder(4, 10, 4, 10)));

        UIManager.put("CheckBox.background", ui(background));
        UIManager.put("CheckBox.foreground", ui(foreground));
        UIManager.put("CheckBox.focus", ui(accent));
        UIManager.put("RadioButton.background", ui(background));
        UIManager.put("RadioButton.foreground", ui(foreground));

        UIManager.put("MenuBar.background", ui(surface));
        UIManager.put("MenuBar.foreground", ui(foreground));
        UIManager.put("MenuBar.border", BorderFactory.createMatteBorder(0, 0, 1, 0, border));
        UIManager.put("Menu.background", ui(surface));
        UIManager.put("Menu.foreground", ui(foreground));
        UIManager.put("Menu.selectionBackground", ui(accent));
        UIManager.put("Menu.selectionForeground", ui(background));
        UIManager.put("MenuItem.background", ui(surface));
        UIManager.put("MenuItem.foreground", ui(foreground));
        UIManager.put("MenuItem.selectionBackground", ui(accent));
        UIManager.put("MenuItem.selectionForeground", ui(background));
        UIManager.put("MenuItem.acceleratorForeground", ui(orchid));
        UIManager.put("PopupMenu.background", ui(surface));
        UIManager.put("PopupMenu.foreground", ui(foreground));
        UIManager.put("PopupMenu.border", BorderFactory.createLineBorder(border));
        UIManager.put("Separator.foreground", ui(border));
        UIManager.put("Separator.background", ui(surface));
        UIManager.put("ToolBar.background", ui(surface));
        UIManager.put("ToolBar.foreground", ui(foreground));
        UIManager.put("ToolBar.border", BorderFactory.createMatteBorder(0, 0, 1, 0, border));

        UIManager.put("TabbedPane.background", ui(background));
        UIManager.put("TabbedPane.foreground", ui(foreground));
        UIManager.put("TabbedPane.selected", ui(surface));
        UIManager.put("TabbedPane.contentAreaColor", ui(background));
        UIManager.put("TabbedPane.selectedTabPadInsets", new Insets(2, 6, 2, 6));
        UIManager.put("TabbedPane.tabAreaBackground", ui(background));
        UIManager.put("TabbedPane.highlight", ui(border));
        UIManager.put("TabbedPane.light", ui(border));
        UIManager.put("TabbedPane.shadow", ui(border));
        UIManager.put("TabbedPane.darkShadow", ui(border));
        UIManager.put("TabbedPane.focus", ui(accent));
        UIManager.put("TabbedPane.contentBorderInsets", new Insets(1, 0, 0, 0));

        UIManager.put("SplitPane.background", ui(background));
        UIManager.put("SplitPane.dividerSize", 5);
        UIManager.put("SplitPane.highlight", ui(border));
        UIManager.put("SplitPane.shadow", ui(border));
        UIManager.put("SplitPaneDivider.border", BorderFactory.createMatteBorder(0, 1, 0, 1, border));

        UIManager.put("ScrollBar.background", ui(background));
        UIManager.put("ScrollBar.foreground", ui(surface));
        UIManager.put("ScrollBar.thumb", ui(border));
        UIManager.put("ScrollBar.thumbDarkShadow", ui(border));
        UIManager.put("ScrollBar.thumbHighlight", ui(orchid));
        UIManager.put("ScrollBar.thumbShadow", ui(border));
        UIManager.put("ScrollBar.track", ui(background));
        UIManager.put("ScrollBar.width", 10);

        UIManager.put("Slider.background", ui(background));
        UIManager.put("Slider.foreground", ui(accent));
        UIManager.put("Spinner.background", ui(surface));
        UIManager.put("Spinner.foreground", ui(foreground));
        UIManager.put("FormattedTextField.background", ui(surface));
        UIManager.put("FormattedTextField.foreground", ui(foreground));
        UIManager.put("ProgressBar.background", ui(surface));
        UIManager.put("ProgressBar.foreground", ui(accent));
        UIManager.put("ProgressBar.selectionBackground", ui(foreground));
        UIManager.put("ProgressBar.selectionForeground", ui(background));

        UIManager.put("Tree.background", ui(background));
        UIManager.put("Tree.foreground", ui(foreground));
        UIManager.put("Tree.textBackground", ui(background));
        UIManager.put("Tree.textForeground", ui(foreground));
        UIManager.put("Tree.selectionBackground", ui(surface));
        UIManager.put("Tree.selectionForeground", ui(accent));
        UIManager.put("Tree.selectionBorderColor", ui(border));

        UIManager.put("Table.background", ui(background));
        UIManager.put("Table.foreground", ui(foreground));
        UIManager.put("Table.selectionBackground", ui(surface));
        UIManager.put("Table.selectionForeground", ui(accent));
        UIManager.put("Table.gridColor", ui(border));
        UIManager.put("TableHeader.background", ui(surface));
        UIManager.put("TableHeader.foreground", ui(foreground));
        UIManager.put("TableHeader.cellBorder", BorderFactory.createMatteBorder(0, 0, 1, 1, border));

        UIManager.put("List.background", ui(surface));
        UIManager.put("List.foreground", ui(foreground));
        UIManager.put("List.selectionBackground", ui(accent));
        UIManager.put("List.selectionForeground", ui(background));

        UIManager.put("OptionPane.background", ui(background));
        UIManager.put("OptionPane.messageForeground", ui(foreground));
        UIManager.put("OptionPane.foreground", ui(foreground));
        UIManager.put("TitledBorder.titleColor", ui(orchid));
        UIManager.put("control", ui(background));
        UIManager.put("text", ui(foreground));
        UIManager.put("nimbusBase", ui(surface));
        UIManager.put("nimbusBlueGrey", ui(surface));
        UIManager.put("nimbusLightBackground", ui(background));
    }

    static Color borderColor(StudioTheme theme) {
        return theme == StudioTheme.ROSE_DARK ? BORDER_DARK : BORDER_LIGHT;
    }

    static void style(JTree tree, StudioTheme theme) {
        tree.setBackground(color(theme.background()));
        tree.setForeground(color(theme.text()));
        tree.setCellRenderer(new RoseTreeRenderer(theme));
    }

    static void style(JTable table, StudioTheme theme) {
        table.setBackground(color(theme.background()));
        table.setForeground(color(theme.text()));
        table.setGridColor(borderColor(theme));
        table.setSelectionBackground(color(theme.surface()));
        table.setSelectionForeground(color(theme.accent()));
        table.setDefaultRenderer(Object.class, new RoseTableRenderer(theme));
        JTableHeader header = table.getTableHeader();
        if (header != null) {
            header.setBackground(color(theme.surface()));
            header.setForeground(color(theme.text()));
            header.setDefaultRenderer(new RoseTableHeaderRenderer(theme));
        }
    }

    static void style(JTabbedPane tabs, StudioTheme theme) {
        tabs.setOpaque(true);
        tabs.setBackground(color(theme.background()));
        tabs.setForeground(color(theme.text()));
        tabs.setUI(new RoseTabbedPaneUI(theme));
    }

    static void style(JSplitPane split, StudioTheme theme) {
        split.setBackground(color(theme.background()));
        split.setDividerSize(5);
        split.setBorder(null);
        split.setUI(new RoseSplitPaneUI(theme));
    }

    static void style(JScrollPane scrollPane, StudioTheme theme) {
        scrollPane.setBackground(color(theme.background()));
        scrollPane.getViewport().setBackground(color(theme.background()));
        scrollPane.setBorder(BorderFactory.createLineBorder(borderColor(theme)));
        if (scrollPane.getVerticalScrollBar() != null) {
            scrollPane.getVerticalScrollBar().setUI(new RoseScrollBarUI(theme));
        }
        if (scrollPane.getHorizontalScrollBar() != null) {
            scrollPane.getHorizontalScrollBar().setUI(new RoseScrollBarUI(theme));
        }
    }

    /** Client property: labels with an accent colour keep it when a hierarchy is re-styled. */
    static final String KEEP_COLOR = "edx.keepColor";

    static <T extends JComponent> T keepColor(T component, Color color) {
        component.setForeground(color);
        component.putClientProperty(KEEP_COLOR, Boolean.TRUE);
        return component;
    }

    static void styleHierarchy(Component root, StudioTheme theme) {
        if (root instanceof JTree tree) {
            style(tree, theme);
        } else if (root instanceof JTable table) {
            style(table, theme);
        } else if (root instanceof JTabbedPane tabs) {
            style(tabs, theme);
        } else if (root instanceof JSplitPane split) {
            style(split, theme);
        } else if (root instanceof JScrollPane scroll) {
            style(scroll, theme);
        } else if (root instanceof JToolBar bar) {
            bar.setBackground(color(theme.surface()));
            bar.setForeground(color(theme.text()));
            bar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, borderColor(theme)));
        } else if (root instanceof JMenuBar menuBar) {
            menuBar.setBackground(color(theme.surface()));
            menuBar.setForeground(color(theme.text()));
        } else if (root instanceof JButton button) {
            button.setBackground(color(theme.surface()));
            button.setForeground(color(theme.text()));
            button.setFocusPainted(false);
        } else if (root instanceof JSpinner spinner) {
            spinner.setBackground(color(theme.surface()));
            spinner.setForeground(color(theme.text()));
            if (spinner.getEditor() instanceof JSpinner.DefaultEditor de) {
                de.getTextField().setBackground(color(theme.surface()));
                de.getTextField().setForeground(color(theme.text()));
                de.getTextField().setCaretColor(color(theme.accent()));
            }
        } else if (root instanceof JComboBox<?> combo) {
            combo.setBackground(color(theme.surface()));
            combo.setForeground(color(theme.text()));
        } else if (root instanceof JTextField field) {
            field.setBackground(color(theme.surface()));
            field.setForeground(color(theme.text()));
            field.setCaretColor(color(theme.accent()));
        } else if (root instanceof JSlider slider) {
            slider.setBackground(color(theme.surface()));
            slider.setForeground(color(theme.accent()));
        } else if (root instanceof JPanel panel) {
            if (panel.isOpaque()) panel.setBackground(color(theme.background()));
            Border b = panel.getBorder();
            if (b instanceof TitledBorder tb) tb.setTitleColor(color(theme.orchid()));
        } else if (root instanceof JLabel || root instanceof JCheckBox || root instanceof JRadioButton) {
            if (!Boolean.TRUE.equals(((JComponent) root).getClientProperty(KEEP_COLOR))) root.setForeground(color(theme.text()));
            if (root instanceof JCheckBox cb) cb.setBackground(color(theme.background()));
            if (root instanceof JRadioButton rb) rb.setBackground(color(theme.background()));
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                styleHierarchy(child, theme);
            }
        }
    }

    private static final class RoseTabbedPaneUI extends BasicTabbedPaneUI {
        private final StudioTheme theme;
        RoseTabbedPaneUI(StudioTheme theme) { this.theme = theme; }

        @Override protected void installDefaults() {
            super.installDefaults();
            highlight = borderColor(theme);
            lightHighlight = borderColor(theme);
            shadow = borderColor(theme);
            darkShadow = borderColor(theme);
            focus = color(theme.accent());
            tabAreaInsets = new Insets(4, 6, 0, 6);
            tabInsets = new Insets(5, 12, 6, 12);
            selectedTabPadInsets = new Insets(1, 0, 1, 0);
        }

        @Override protected void paintTabBackground(Graphics g, int tabPlacement, int tabIndex,
                int x, int y, int w, int h, boolean isSelected) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setColor(isSelected ? color(theme.surface()) : color(theme.background()));
            g2.fillRect(x, y, w, h);
            if (isSelected) {
                g2.setColor(color(theme.accent()));
                if (tabPlacement == TOP) g2.fillRect(x, y + h - 2, w, 2);
                else g2.fillRect(x, y, w, 2);
            }
            g2.dispose();
        }

        @Override protected void paintTabBorder(Graphics g, int tabPlacement, int tabIndex,
                int x, int y, int w, int h, boolean isSelected) {
            g.setColor(borderColor(theme));
            g.drawRect(x, y, w - 1, h - 1);
        }

        @Override protected void paintText(Graphics g, int tabPlacement, Font font, FontMetrics metrics,
                int tabIndex, String title, Rectangle textRect, boolean isSelected) {
            g.setFont(font);
            g.setColor(isSelected ? color(theme.accent()) : color(theme.text()));
            g.drawString(title, textRect.x, textRect.y + metrics.getAscent());
        }

        @Override protected void paintFocusIndicator(Graphics g, int tabPlacement, Rectangle[] rects,
                int tabIndex, Rectangle iconRect, Rectangle textRect, boolean isSelected) {
            // Suppress dotted focus ring for crisp E_DX Rose aesthetic.
        }

        @Override protected void paintContentBorder(Graphics g, int tabPlacement, int selectedIndex) {
            g.setColor(borderColor(theme));
            int width = tabPane.getWidth();
            int height = tabPane.getHeight();
            Insets insets = tabPane.getInsets();
            int top = calculateTabAreaHeight(tabPlacement, runCount, maxTabHeight);
            g.drawLine(insets.left, insets.top + top, width - insets.right - 1, insets.top + top);
        }
    }

    private static final class RoseScrollBarUI extends BasicScrollBarUI {
        private final StudioTheme theme;
        RoseScrollBarUI(StudioTheme theme) { this.theme = theme; }

        @Override protected void configureScrollBarColors() {
            trackColor = color(theme.background());
            thumbColor = borderColor(theme);
            thumbHighlightColor = color(theme.orchid());
            thumbDarkShadowColor = borderColor(theme);
            thumbLightShadowColor = borderColor(theme);
        }

        @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
        @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }

        private static JButton zeroButton() {
            JButton button = new JButton();
            button.setPreferredSize(new Dimension(0, 0));
            button.setMinimumSize(new Dimension(0, 0));
            button.setMaximumSize(new Dimension(0, 0));
            return button;
        }

        @Override protected void paintThumb(Graphics g, JComponent c, Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isDragging || isThumbRollover() ? color(theme.orchid()) : borderColor(theme));
            g2.fillRoundRect(thumbBounds.x + 2, thumbBounds.y + 2,
                Math.max(2, thumbBounds.width - 4), Math.max(2, thumbBounds.height - 4), 6, 6);
            g2.dispose();
        }
    }

    private static final class RoseSplitPaneUI extends BasicSplitPaneUI {
        private final StudioTheme theme;
        RoseSplitPaneUI(StudioTheme theme) { this.theme = theme; }

        @Override public BasicSplitPaneDivider createDefaultDivider() {
            return new BasicSplitPaneDivider(this) {
                @Override public void paint(Graphics g) {
                    g.setColor(color(theme.background()));
                    g.fillRect(0, 0, getWidth(), getHeight());
                    g.setColor(borderColor(theme));
                    if (orientation == JSplitPane.HORIZONTAL_SPLIT) {
                        int mid = getWidth() / 2;
                        g.drawLine(mid, 0, mid, getHeight());
                    } else {
                        int mid = getHeight() / 2;
                        g.drawLine(0, mid, getWidth(), mid);
                    }
                }
            };
        }
    }

    private static final class RoseTreeRenderer extends DefaultTreeCellRenderer {
        private final StudioTheme theme;
        RoseTreeRenderer(StudioTheme theme) { this.theme = theme; setOpaque(true); }
        @Override public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected,
                boolean expanded, boolean leaf, int row, boolean focused) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focused);
            setBackground(selected ? color(theme.surface()) : color(theme.background()));
            setForeground(selected ? color(theme.accent()) : color(theme.text()));
            setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
            return this;
        }
    }

    private static final class RoseTableRenderer extends DefaultTableCellRenderer {
        private final StudioTheme theme;
        RoseTableRenderer(StudioTheme theme) { this.theme = theme; setOpaque(true); }
        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                boolean focused, int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            setBackground(selected ? color(theme.surface()) : color(theme.background()));
            setForeground(selected ? color(theme.accent()) : color(theme.text()));
            return this;
        }
    }

    private static final class RoseTableHeaderRenderer extends DefaultTableCellRenderer {
        private final StudioTheme theme;
        RoseTableHeaderRenderer(StudioTheme theme) { this.theme = theme; setOpaque(true); }
        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                boolean focused, int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focused, row, column);
            setBackground(color(theme.surface()));
            setForeground(color(theme.orchid()));
            setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 1, borderColor(theme)),
                BorderFactory.createEmptyBorder(4, 6, 4, 6)));
            return this;
        }
    }

    private static Color color(String value) { return Color.decode(value); }
    private static ColorUIResource ui(Color value) { return new ColorUIResource(value); }
}
