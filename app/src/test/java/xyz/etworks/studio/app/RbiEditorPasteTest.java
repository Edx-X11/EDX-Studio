package xyz.etworks.studio.app;

import org.junit.jupiter.api.Test;
import xyz.etworks.studio.core.RbiSyntaxTokenizer;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.SwingUtilities;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class RbiEditorPasteTest {
    @Test void multilineCrLfPasteKeepsCaretHighlightsAndSupportsUndoRedo() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless(),
            "Swing text components need a display; CI runs this under Xvfb");
        AtomicReference<RbiEditorPanel> panelRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            var panel = new RbiEditorPanel(StudioTheme.ROSE_DARK, "fn first() {}\n");
            panel.pasteAt(0, "let rose = 1;\r\n@server\r\nfn second() {}\r\n");
            panelRef.set(panel);
        });
        var panel = panelRef.get();
        String text = panel.source();
        String pasted = "let rose = 1;\n@server\nfn second() {}\n";
        assertTrue(text.startsWith(pasted));
        assertEquals(pasted.length(), panel.caretPosition());
        var tokens = RbiSyntaxTokenizer.tokenize(text).tokens();
        assertTrue(tokens.stream().anyMatch(t -> t.text().equals("@server")));
        assertTrue(tokens.stream().anyMatch(t -> t.text().equals("second")));

        SwingUtilities.invokeAndWait(() -> {
            assertTrue(panel.undo());
            assertEquals("fn first() {}\n", panel.source());
            assertTrue(panel.redo());
            assertTrue(panel.source().startsWith(pasted));
        });
    }
}
