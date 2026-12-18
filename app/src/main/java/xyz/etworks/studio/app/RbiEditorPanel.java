package xyz.etworks.studio.app;

import xyz.etworks.studio.core.PieceTableBuffer;
import xyz.etworks.studio.core.RbiSyntaxTokenizer;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.function.Consumer;

final class RbiEditorPanel extends JPanel {
    private static final String DEFAULT_SOURCE =
        "// RBIScript\n@server\nfn main() {\n    let tempo = 120 bpm;\n    let message = $\"Hello {tempo}\";\n}\n";

    private final JTextPane editor = new JTextPane();
    private final JScrollPane scrollPane;
    private final JLabel status = new JLabel("Ready");
    private StudioTheme theme;
    private final PieceTableBuffer buffer;
    private boolean syncBuffer = true;
    private Consumer<String> diagnosticSink = ignored -> {};
    private Runnable changeSink = () -> {};

    RbiEditorPanel(StudioTheme theme) {
        this(theme, DEFAULT_SOURCE);
    }

    RbiEditorPanel(StudioTheme theme, String initialSource) {
        super(new BorderLayout());
        this.theme = theme;
        setBackground(Color.decode(theme.background()));
        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        String canonical = PieceTableBuffer.normalizeNewlines(initialSource == null ? "" : initialSource);
        editor.getDocument().putProperty(DefaultEditorKit.EndOfLineStringProperty, "\n");
        editor.setText(canonical);
        editor.setCaretPosition(0);
        buffer = new PieceTableBuffer(canonical);

        ((AbstractDocument) editor.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr) throws BadLocationException {
                String normalized = PieceTableBuffer.normalizeNewlines(string);
                if (syncBuffer && !normalized.isEmpty()) buffer.insert(offset, normalized);
                fb.insertString(offset, normalized, attr);
            }
            @Override public void remove(FilterBypass fb, int offset, int length) throws BadLocationException {
                if (syncBuffer) buffer.delete(offset, length);
                fb.remove(offset, length);
            }
            @Override public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
                String normalized = PieceTableBuffer.normalizeNewlines(text);
                if (syncBuffer) buffer.replace(offset, length, normalized);
                fb.replace(offset, length, normalized, attrs);
            }
        });

        installUndoRedo();
        editor.setBackground(Color.decode(theme.background()));
        editor.setForeground(Color.decode(theme.text()));
        editor.setCaretColor(Color.decode(theme.accent()));
        editor.setSelectionColor(Color.decode(theme.surface()));
        editor.setSelectedTextColor(Color.decode(theme.text()));
        editor.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        scrollPane = new JScrollPane(editor);
        add(scrollPane, BorderLayout.CENTER);
        status.setOpaque(true);
        status.setBackground(Color.decode(theme.surface()));
        status.setForeground(Color.decode(theme.text()));
        status.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        add(status, BorderLayout.SOUTH);

        editor.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) {
                changeSink.run();
                SwingUtilities.invokeLater(RbiEditorPanel.this::refresh);
            }
            public void removeUpdate(DocumentEvent e) {
                changeSink.run();
                SwingUtilities.invokeLater(RbiEditorPanel.this::refresh);
            }
            public void changedUpdate(DocumentEvent e) { }
        });
        editor.addCaretListener(e -> updateStatus());
        refresh();
    }

    private void installUndoRedo() {
        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        InputMap im = editor.getInputMap(WHEN_FOCUSED);
        ActionMap am = editor.getActionMap();
        im.put(KeyStroke.getKeyStroke('Z', mask), "edx.undo");
        am.put("edx.undo", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { undo(); }
        });
        im.put(KeyStroke.getKeyStroke('Y', mask), "edx.redo");
        im.put(KeyStroke.getKeyStroke('Z', mask | ActionEvent.SHIFT_MASK), "edx.redo");
        am.put("edx.redo", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) { redo(); }
        });
    }

    boolean undo() {
        if (!buffer.undo()) return false;
        syncDocumentFromBuffer(Math.min(caretPosition(), buffer.length()));
        return true;
    }

    boolean redo() {
        if (!buffer.redo()) return false;
        syncDocumentFromBuffer(Math.min(caretPosition(), buffer.length()));
        return true;
    }

    PieceTableBuffer buffer() { return buffer; }
    String source() { return buffer.getText(); }
    int caretPosition() { return editor.getCaretPosition(); }
    void setCaretPosition(int offset) { editor.setCaretPosition(Math.max(0, Math.min(offset, editor.getDocument().getLength()))); }
    Point scrollPosition() { return scrollPane.getViewport().getViewPosition(); }
    void setScrollPosition(Point point) { if (point != null) SwingUtilities.invokeLater(() -> scrollPane.getViewport().setViewPosition(point)); }
    void setChangeSink(Runnable sink) { changeSink = sink == null ? () -> {} : sink; }
    void pasteAt(int offset, String text) { setCaretPosition(offset); editor.replaceSelection(text == null ? "" : text); }

    void loadSource(String source) {
        String normalized = PieceTableBuffer.normalizeNewlines(source == null ? "" : source);
        buffer.reset(normalized);
        syncDocumentFromBuffer(0);
        changeSink.run();
    }

    void applyProposal(int start, int length, String text) {
        String normalized = PieceTableBuffer.normalizeNewlines(text == null ? "" : text);
        buffer.replace(start, length, normalized);
        syncDocumentFromBuffer(Math.min(buffer.length(), start + normalized.length()));
        changeSink.run();
    }

    private void syncDocumentFromBuffer(int caret) {
        syncBuffer = false;
        try {
            Document doc = editor.getDocument();
            doc.putProperty(DefaultEditorKit.EndOfLineStringProperty, "\n");
            ((AbstractDocument) doc).replace(0, doc.getLength(), buffer.getText(), null);
            setCaretPosition(caret);
        } catch (BadLocationException ignored) {
        } finally {
            syncBuffer = true;
        }
        refresh();
    }

    void setDiagnosticSink(Consumer<String> sink) { diagnosticSink = sink == null ? ignored -> {} : sink; }

    void setTheme(StudioTheme next) {
        theme = next;
        setBackground(Color.decode(theme.background()));
        editor.setBackground(Color.decode(theme.background()));
        editor.setForeground(Color.decode(theme.text()));
        editor.setCaretColor(Color.decode(theme.accent()));
        editor.setSelectionColor(Color.decode(theme.surface()));
        editor.setSelectedTextColor(Color.decode(theme.text()));
        status.setBackground(Color.decode(theme.surface()));
        status.setForeground(Color.decode(theme.text()));
        refresh();
    }

    private String documentText() {
        Document doc = editor.getDocument();
        try {
            return doc.getText(0, doc.getLength());
        } catch (BadLocationException e) {
            return buffer.getText();
        }
    }

    private void refresh() {
        String source = documentText();
        RbiSyntaxTokenizer.Result result = RbiSyntaxTokenizer.tokenize(source);
        StyledDocument doc = editor.getStyledDocument();
        Style base = editor.addStyle("base", null);
        StyleConstants.setForeground(base, Color.decode(theme.text()));
        doc.setCharacterAttributes(0, doc.getLength(), base, true);
        for (RbiSyntaxTokenizer.Token token : result.tokens()) {
            Color color = switch (token.kind()) {
                case KEYWORD -> Color.decode(theme.accent());
                case DECORATOR, TYPE -> Color.decode(theme.orchid());
                case UNIT -> Color.decode(theme.accent());
                case STRING -> new Color(0x86, 0xEF, 0xAC);
                case COMMENT -> new Color(0x9B, 0x8F, 0xA6);
                case NUMBER -> new Color(0xFB, 0xBF, 0x72);
                default -> null;
            };
            if (color != null && token.end() <= doc.getLength()) {
                SimpleAttributeSet attrs = new SimpleAttributeSet();
                StyleConstants.setForeground(attrs, color);
                doc.setCharacterAttributes(token.start(), token.end() - token.start(), attrs, true);
            }
        }
        updateStatus();
    }

    private void updateStatus() {
        int caret = editor.getCaretPosition();
        String text = documentText();
        int line = 1, column = 1;
        for (int i = 0; i < Math.min(caret, text.length()); i++) {
            if (text.charAt(i) == '\n') { line++; column = 1; } else column++;
        }
        var result = RbiSyntaxTokenizer.tokenize(text);
        String diagnostic = result.diagnostics().isEmpty() ? "Brackets balanced" : result.diagnostics().get(0).message();
        status.setText(".rbis  |  Ln " + line + ", Col " + column + "  |  " + diagnostic);
        status.setForeground(result.diagnostics().isEmpty() ? Color.decode(theme.text()) : new Color(0xF8, 0x71, 0x71));
        diagnosticSink.accept(result.diagnostics().isEmpty() ? "RBIScript: brackets balanced" : "RBIScript: " + result.diagnostics().get(0).message());
    }
}
