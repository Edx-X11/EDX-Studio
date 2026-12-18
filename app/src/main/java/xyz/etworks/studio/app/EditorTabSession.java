package xyz.etworks.studio.app;

import java.nio.file.Path;
import java.awt.Point;
import java.util.Objects;

/** Persistent document state kept independently of workspace component rebuilds. */
final class EditorTabSession {
    private Path path;
    private final RbiEditorPanel editor;
    private String savedText;
    private Runnable changeListener=()->{};
    private int caretPosition;
    private Point scrollPosition=new Point();
    EditorTabSession(Path path,RbiEditorPanel editor,String savedText){this.path=path;this.editor=Objects.requireNonNull(editor);this.savedText=Objects.requireNonNullElse(savedText,"");}
    Path path(){return path;}void setPath(Path value){path=value;}RbiEditorPanel editor(){return editor;}
    boolean dirty(){return !editor.source().equals(savedText);}
    void markSaved(){savedText=editor.source();changeListener.run();}
    void setChangeListener(Runnable listener){changeListener=listener==null?()->{}:listener;editor.setChangeSink(changeListener);}
    String title(){String name=path==null?"Untitled.rbis":path.getFileName().toString();return dirty()?"* "+name:name;}
    void capture(){caretPosition=editor.caretPosition();scrollPosition=editor.scrollPosition();}
    void restore(){editor.setCaretPosition(caretPosition);editor.setScrollPosition(scrollPosition);}
}
