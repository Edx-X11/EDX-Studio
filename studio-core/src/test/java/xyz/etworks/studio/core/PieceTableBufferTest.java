package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PieceTableBufferTest {
    @Test
    void insertsDeletesAndUndoRedo() {
        PieceTableBuffer buffer = new PieceTableBuffer("hello");
        buffer.insert(5, " world");
        assertEquals("hello world", buffer.getText());
        buffer.delete(5, 6);
        assertEquals("hello", buffer.getText());
        assertTrue(buffer.undo());
        assertEquals("hello world", buffer.getText());
        assertTrue(buffer.redo());
        assertEquals("hello", buffer.getText());
    }

    @Test
    void validatesBoundsAndCoalescesContent() {
        PieceTableBuffer buffer = new PieceTableBuffer("");
        buffer.insert(0, "rbis");
        assertEquals(1, buffer.lineCount());
        assertThrows(IndexOutOfBoundsException.class, () -> buffer.insert(5, "bad"));
        assertThrows(IndexOutOfBoundsException.class, () -> buffer.insert(Integer.MAX_VALUE, "bad"));
        assertThrows(IndexOutOfBoundsException.class, () -> buffer.delete(1, Integer.MAX_VALUE));
    }

    @Test
    void insertsAtPieceBoundariesAndCountsLines() {
        PieceTableBuffer buffer = new PieceTableBuffer("ab\n");
        buffer.insert(0, "start\n");
        buffer.insert(buffer.length(), "end");
        assertEquals("start\nab\nend", buffer.getText());
        assertEquals(3, buffer.lineCount());
    }
}
