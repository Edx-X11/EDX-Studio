package xyz.etworks.studio.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class PieceTableBuffer {
    public enum BufferKind { ORIGINAL, ADD }
    public record Piece(BufferKind kind, int start, int length) {}

    private final String original;
    private final StringBuilder additions = new StringBuilder();
    private List<Piece> pieces = new ArrayList<>();
    private final Deque<List<Piece>> undo = new ArrayDeque<>();
    private final Deque<List<Piece>> redo = new ArrayDeque<>();
    private int length;

    public PieceTableBuffer(String initial) {
        original = normalizeNewlines(initial);
        if (!original.isEmpty()) pieces.add(new Piece(BufferKind.ORIGINAL, 0, original.length()));
        length = original.length();
    }

    public int length() { return length; }

    public void insert(int offset, String text) {
        checkRange(offset, 0);
        text = normalizeNewlines(text);
        if (text.isEmpty()) return;
        saveUndo();
        int start = additions.length();
        additions.append(text);
        splitAndApply(offset, new Piece(BufferKind.ADD, start, text.length()));
        length += text.length();
        redo.clear();
    }

    public void delete(int offset, int count) {
        if (count < 0 || offset < 0 || offset > length - count)
            throw new IndexOutOfBoundsException("Delete range out of bounds");
        if (count == 0) return;
        saveUndo();
        int deleteEnd = offset + count;
        List<Piece> next = new ArrayList<>();
        int cursor = 0;
        for (Piece piece : pieces) {
            int pieceEnd = cursor + piece.length;
            if (pieceEnd <= offset || cursor >= deleteEnd) {
                next.add(piece);
            } else {
                if (offset > cursor) next.add(new Piece(piece.kind, piece.start, offset - cursor));
                if (deleteEnd < pieceEnd)
                    next.add(new Piece(piece.kind, piece.start + deleteEnd - cursor, pieceEnd - deleteEnd));
            }
            cursor = pieceEnd;
        }
        pieces = coalesce(next);
        length -= count;
        redo.clear();
    }

    /** Replaces one range as a single undoable edit. */
    public void replace(int offset, int count, String text) {
        if (count < 0 || offset < 0 || offset > length - count)
            throw new IndexOutOfBoundsException("Replace range out of bounds");
        String replacement = normalizeNewlines(text);
        if (count == 0 && replacement.isEmpty()) return;
        saveUndo();
        int end = offset + count;
        List<Piece> kept = new ArrayList<>();
        int cursor = 0;
        for (Piece piece : pieces) {
            int pieceEnd = cursor + piece.length;
            if (pieceEnd <= offset || cursor >= end) kept.add(piece);
            else {
                if (offset > cursor) kept.add(new Piece(piece.kind, piece.start, offset - cursor));
                if (end < pieceEnd) kept.add(new Piece(piece.kind, piece.start + end - cursor, pieceEnd - end));
            }
            cursor = pieceEnd;
        }
        if (!replacement.isEmpty()) {
            int start = additions.length(); additions.append(replacement);
            int position = 0, insertion = kept.size();
            for (int i=0;i<kept.size();i++) { int next=position+kept.get(i).length(); if(offset<=next){insertion=i+(offset>position?1:0);break;}position=next; }
            if (offset == 0) insertion = 0;
            kept.add(insertion, new Piece(BufferKind.ADD, start, replacement.length()));
        }
        pieces = coalesce(kept); length += replacement.length() - count; redo.clear();
    }

    /** Converts platform paste line endings to the buffer's canonical LF form. */
    public static String normalizeNewlines(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** Resets buffer contents and clears undo/redo history (used when loading a file). */
    public void reset(String text) {
        String normalized = normalizeNewlines(text);
        pieces.clear();
        additions.setLength(0);
        undo.clear();
        redo.clear();
        if (!normalized.isEmpty()) {
            int start = 0;
            additions.append(normalized);
            pieces.add(new Piece(BufferKind.ADD, start, normalized.length()));
        }
        length = normalized.length();
    }

    public boolean undo() {
        if (undo.isEmpty()) return false;
        redo.push(List.copyOf(pieces));
        pieces = new ArrayList<>(undo.pop());
        recomputeLength();
        return true;
    }

    public boolean redo() {
        if (redo.isEmpty()) return false;
        undo.push(List.copyOf(pieces));
        pieces = new ArrayList<>(redo.pop());
        recomputeLength();
        return true;
    }

    public String getText() {
        StringBuilder result = new StringBuilder(length);
        for (Piece piece : pieces) {
            if (piece.kind == BufferKind.ORIGINAL)
                result.append(original, piece.start, piece.start + piece.length);
            else
                result.append(additions, piece.start, piece.start + piece.length);
        }
        return result.toString();
    }

    public int lineCount() {
        int lines = 1;
        String text = getText();
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') lines++;
        return lines;
    }

    private void splitAndApply(int offset, Piece inserted) {
        List<Piece> next = new ArrayList<>(pieces.size() + 2);
        int cursor = 0;
        boolean placed = false;
        for (Piece piece : pieces) {
            int pieceEnd = cursor + piece.length;
            if (!placed && offset >= cursor && offset <= pieceEnd) {
                int relative = offset - cursor;
                if (relative > 0)
                    next.add(new Piece(piece.kind, piece.start, relative));
                next.add(inserted);
                if (relative < piece.length)
                    next.add(new Piece(piece.kind, piece.start + relative, piece.length - relative));
                placed = true;
            } else {
                next.add(piece);
            }
            cursor = pieceEnd;
        }
        if (!placed) next.add(inserted);
        pieces = coalesce(next);
    }

    private void saveUndo() { undo.push(List.copyOf(pieces)); }
    private void recomputeLength() {
        length = pieces.stream().mapToInt(Piece::length).sum();
    }
    private void checkRange(int offset, int count) {
        if (offset < 0 || count < 0 || offset > length - count)
            throw new IndexOutOfBoundsException("Offset out of bounds");
    }
    private static List<Piece> coalesce(List<Piece> raw) {
        if (raw.isEmpty()) return raw;
        List<Piece> result = new ArrayList<>(raw.size());
        Piece previous = raw.get(0);
        for (int i = 1; i < raw.size(); i++) {
            Piece current = raw.get(i);
            if (previous.kind == current.kind && previous.start + previous.length == current.start) {
                previous = new Piece(previous.kind, previous.start, previous.length + current.length);
            } else {
                result.add(previous);
                previous = current;
            }
        }
        result.add(previous);
        return result;
    }
}
