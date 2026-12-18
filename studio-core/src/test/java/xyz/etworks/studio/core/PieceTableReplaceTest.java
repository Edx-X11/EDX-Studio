package xyz.etworks.studio.core;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PieceTableReplaceTest {
    @Test void replaceIsOneAtomicUndoStep(){PieceTableBuffer b=new PieceTableBuffer("abcde");b.replace(1,3,"XYZ");assertEquals("aXYZe",b.getText());assertTrue(b.undo());assertEquals("abcde",b.getText());assertTrue(b.redo());assertEquals("aXYZe",b.getText());}
    @Test void insertAndReplaceNormalizeWindowsPasteLineEndingsAndKeepLines(){PieceTableBuffer b=new PieceTableBuffer("start\nend");b.insert(5,"\r\nlet x = 1;\r\nlet y = 2;");assertEquals("start\nlet x = 1;\nlet y = 2;\nend",b.getText());assertEquals(31,b.length());b.replace(5,1,"\r\n");assertEquals("start\nlet x = 1;\nlet y = 2;\nend",b.getText());assertTrue(b.getText().contains("\nlet x"));}
}
