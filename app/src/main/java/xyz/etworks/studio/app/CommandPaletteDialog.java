package xyz.etworks.studio.app;

import xyz.etworks.studio.core.CommandRegistry;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.*;

/**
 * Keyboard-first Command Palette (Ctrl+Shift+P / Cmd+Shift+P): type a few letters of any
 * action, workspace, template or setting, then press Enter.
 */
final class CommandPaletteDialog {
    private CommandPaletteDialog() {}

    static void show(JFrame owner, CommandRegistry registry, StudioTheme theme) {
        JDialog dialog = new JDialog(owner, "Command Palette", true);
        dialog.setUndecorated(true);
        Color bg = Color.decode(theme.surface());
        Color fg = Color.decode(theme.text());
        Color accent = Color.decode(theme.accent());
        Color orchid = Color.decode(theme.orchid());

        JTextField query = new JTextField();
        query.putClientProperty("JTextField.placeholderText", "Type a command…");
        query.getAccessibleContext().setAccessibleName("Search commands");
        query.setFont(query.getFont().deriveFont(15f));
        query.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, StudioLookAndFeel.borderColor(theme)),
            BorderFactory.createEmptyBorder(10, 12, 10, 12)));

        DefaultListModel<CommandRegistry.Command> model = new DefaultListModel<>();
        JList<CommandRegistry.Command> list = new JList<>(model);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(12);
        list.setCellRenderer(new ListCellRenderer<>() {
            private final JPanel row = new JPanel(new BorderLayout(10, 0));
            private final JLabel label = new JLabel();
            private final JLabel key = new JLabel();
            {
                row.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
                row.add(label, BorderLayout.CENTER);
                row.add(key, BorderLayout.EAST);
                key.setFont(key.getFont().deriveFont(Font.PLAIN, 11f));
            }
            @Override public Component getListCellRendererComponent(JList<? extends CommandRegistry.Command> l,
                    CommandRegistry.Command value, int index, boolean selected, boolean focus) {
                Color categoryColor = selected ? Color.decode(theme.background()) : orchid;
                String hex = String.format("#%06X", categoryColor.getRGB() & 0xFFFFFF);
                String description = value.description().isBlank() ? "" : "<br><span style='font-size:90%'>" + ErrorBanner.escape(value.description()) + "</span>";
                label.setText("<html><span style='color:" + hex + "'>" + ErrorBanner.escape(value.category())
                    + ":</span> " + ErrorBanner.escape(value.title()) + description + "</html>");
                key.setText(value.keybinding());
                row.setBackground(selected ? accent : bg);
                label.setForeground(selected ? Color.decode(theme.background()) : fg);
                key.setForeground(selected ? Color.decode(theme.background()) : orchid);
                row.getAccessibleContext().setAccessibleName(value.label());
                return row;
            }
        });

        Runnable refresh = () -> {
            model.clear();
            for (CommandRegistry.Match match : registry.search(query.getText(), 60)) model.addElement(match.command());
            if (!model.isEmpty()) list.setSelectedIndex(0);
        };
        query.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { refresh.run(); }
            public void removeUpdate(DocumentEvent e) { refresh.run(); }
            public void changedUpdate(DocumentEvent e) { refresh.run(); }
        });

        Runnable runSelected = () -> {
            CommandRegistry.Command chosen = list.getSelectedValue();
            dialog.dispose();
            if (chosen != null) SwingUtilities.invokeLater(() -> registry.run(chosen.id()));
        };
        query.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                int size = model.getSize();
                if (size == 0) return;
                int index = Math.max(0, list.getSelectedIndex());
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_DOWN -> { list.setSelectedIndex((index + 1) % size); e.consume(); }
                    case KeyEvent.VK_UP -> { list.setSelectedIndex((index - 1 + size) % size); e.consume(); }
                    case KeyEvent.VK_PAGE_DOWN -> { list.setSelectedIndex(Math.min(size - 1, index + 8)); e.consume(); }
                    case KeyEvent.VK_PAGE_UP -> { list.setSelectedIndex(Math.max(0, index - 8)); e.consume(); }
                    default -> { return; }
                }
                list.ensureIndexIsVisible(list.getSelectedIndex());
            }
        });
        query.addActionListener(e -> runSelected.run());
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() >= 1) runSelected.run(); }
        });
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addWindowFocusListener(new WindowAdapter() {
            @Override public void windowLostFocus(WindowEvent e) { dialog.dispose(); }
        });

        JLabel hint = new JLabel("↑↓ to choose · Enter to run · Esc to close");
        hint.setBorder(BorderFactory.createEmptyBorder(6, 12, 8, 12));
        hint.setFont(hint.getFont().deriveFont(11f));

        JPanel content = new JPanel(new BorderLayout());
        content.setBorder(BorderFactory.createLineBorder(accent, 1));
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        content.add(query, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(hint, BorderLayout.SOUTH);
        StudioLookAndFeel.styleHierarchy(content, theme);
        list.setBackground(bg);
        query.setBackground(bg);
        query.setForeground(fg);
        query.setCaretColor(accent);
        StudioLookAndFeel.keepColor(hint, orchid);
        dialog.setContentPane(content);

        refresh.run();
        int width = Math.min(680, Math.max(420, owner.getWidth() - 120));
        dialog.setSize(width, 460);
        Point origin = owner.getLocationOnScreen();
        dialog.setLocation(origin.x + (owner.getWidth() - width) / 2, origin.y + 80);
        SwingUtilities.invokeLater(query::requestFocusInWindow);
        dialog.setVisible(true);
    }
}
