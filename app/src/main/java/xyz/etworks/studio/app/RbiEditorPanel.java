package xyz.etworks.studio.app;

import xyz.etworks.studio.core.RbiSyntaxTokenizer;
import xyz.etworks.studio.core.PieceTableBuffer;
import xyz.etworks.studio.core.StudioTheme;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.text.*;
import java.awt.*;
import java.util.function.Consumer;

final class RbiEditorPanel extends JPanel {
    private final JTextPane editor = new JTextPane();
    private final JLabel status = new JLabel("Ready");
    private StudioTheme theme;
    private final PieceTableBuffer buffer;
    private Consumer<String> diagnosticSink = ignored -> {};
    RbiEditorPanel(StudioTheme theme) {
        super(new BorderLayout()); this.theme = theme;
        setBackground(Color.decode(theme.background()));
        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        editor.setText("// RBIScript\n@server\nfn main() {\n    let tempo = 120 bpm;\n    let message = $\"Hello {tempo}\";\n}\n");
        buffer = new PieceTableBuffer(editor.getText());
        ((AbstractDocument) editor.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr) throws BadLocationException {
                if (string != null) buffer.insert(offset, string);
                fb.insertString(offset, string, attr);
            }
            @Override public void remove(FilterBypass fb, int offset, int length) throws BadLocationException {
                buffer.delete(offset, length); fb.remove(offset, length);
            }
            @Override public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
                if (length > 0) buffer.delete(offset, length);
                if (text != null && !text.isEmpty()) buffer.insert(offset, text);
                fb.replace(offset, length, text, attrs);
            }
        });
        editor.setBackground(Color.decode(theme.background())); editor.setForeground(Color.decode(theme.text()));
        editor.setCaretColor(Color.decode(theme.accent())); editor.setSelectionColor(Color.decode(theme.surface()));
        editor.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        add(new JScrollPane(editor), BorderLayout.CENTER);
        status.setOpaque(true); status.setBackground(Color.decode(theme.surface())); status.setForeground(Color.decode(theme.text()));
        status.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12)); add(status, BorderLayout.SOUTH);
        editor.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { refresh(); }
            public void removeUpdate(DocumentEvent e) { refresh(); }
            public void changedUpdate(DocumentEvent e) { }
        });
        editor.addCaretListener(e -> updateStatus()); refresh();
    }
    PieceTableBuffer buffer() { return buffer; }
    String source() { return buffer.getText(); }
    void loadSource(String source) { editor.setText(source == null ? "" : source); }
    void setDiagnosticSink(Consumer<String> sink) { diagnosticSink = sink == null ? ignored -> {} : sink; }
    void setTheme(StudioTheme next) { theme = next; setBackground(Color.decode(theme.background())); editor.setBackground(Color.decode(theme.background())); editor.setForeground(Color.decode(theme.text())); editor.setCaretColor(Color.decode(theme.accent())); refresh(); }
    private void refresh() {
        String source = editor.getText(); RbiSyntaxTokenizer.Result result = RbiSyntaxTokenizer.tokenize(source);
        StyledDocument doc = editor.getStyledDocument();
        Style base = editor.addStyle("base", null); StyleConstants.setForeground(base, Color.decode(theme.text()));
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
            if (color != null && token.end() <= doc.getLength()) { SimpleAttributeSet attrs = new SimpleAttributeSet(); StyleConstants.setForeground(attrs, color); doc.setCharacterAttributes(token.start(), token.end() - token.start(), attrs, true); }
        }
        updateStatus();
    }
    private void updateStatus() {
        int caret = editor.getCaretPosition(); String text = editor.getText(); int line = 1, column = 1;
        for (int i = 0; i < Math.min(caret, text.length()); i++) { if (text.charAt(i) == '\n') { line++; column = 1; } else column++; }
        var result = RbiSyntaxTokenizer.tokenize(text);
        String diagnostic = result.diagnostics().isEmpty() ? "Brackets balanced" : result.diagnostics().get(0).message();
        status.setText(".rbis  |  Ln " + line + ", Col " + column + "  |  " + diagnostic);
        status.setForeground(result.diagnostics().isEmpty() ? Color.decode(theme.text()) : new Color(0xF8, 0x71, 0x71));
        diagnosticSink.accept(result.diagnostics().isEmpty() ? "RBIScript: brackets balanced" : "RBIScript: " + result.diagnostics().get(0).message());
    }
}
