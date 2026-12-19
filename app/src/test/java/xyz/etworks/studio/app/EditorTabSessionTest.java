package xyz.etworks.studio.app;

import org.junit.jupiter.api.Test;
import xyz.etworks.studio.core.StudioTheme;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class EditorTabSessionTest {
    @Test
    void preservesBufferDirtyIndicatorCaretAndLookAndFeelDefaults() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless(),
            "Swing text components need a display; CI runs this under Xvfb");
        AtomicReference<EditorTabSession> ref = new AtomicReference<>();
        AtomicInteger changes = new AtomicInteger();
        SwingUtilities.invokeAndWait(() -> {
            StudioLookAndFeel.apply(StudioTheme.ROSE_DARK);
            assertEquals(Color.decode(StudioTheme.ROSE_DARK.surface()), UIManager.getColor("TabbedPane.selected"));
            assertEquals(Color.decode(StudioTheme.ROSE_DARK.background()), UIManager.getColor("Panel.background"));

            var editor = new RbiEditorPanel(StudioTheme.ROSE_DARK, "fn main() {}\n");
            var session = new EditorTabSession(Path.of("scripts/main.rbis"), editor, "fn main() {}\n");
            session.setChangeListener(changes::incrementAndGet);
            assertFalse(session.dirty());
            assertEquals("main.rbis", session.title());

            editor.pasteAt(0, "let a = 1;\r\n");
            session.capture();
            assertTrue(session.dirty());
            assertEquals("* main.rbis", session.title());

            session.markSaved();
            assertFalse(session.dirty());
            session.restore();
            assertTrue(editor.caretPosition() >= 0);

            StudioLookAndFeel.apply(StudioTheme.ROSE_DAWN);
            assertEquals(Color.decode(StudioTheme.ROSE_DAWN.background()), UIManager.getColor("Panel.background"));
            ref.set(session);
        });
        assertNotNull(ref.get());
        assertTrue(changes.get() > 0);
    }
}
