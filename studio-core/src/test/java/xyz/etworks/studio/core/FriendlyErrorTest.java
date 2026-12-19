package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.util.zip.ZipException;

import static org.junit.jupiter.api.Assertions.*;

class FriendlyErrorTest {
    @Test void explainsCommonFileProblemsWithAFix() {
        var denied = FriendlyError.from("save main.rbis", new UncheckedIOException(new AccessDeniedException("C:\\Program Files\\x.rbis")));
        assertEquals("No permission to write there", denied.title());
        assertEquals(FriendlyError.FIX_CHOOSE_FOLDER, denied.fixId());
        assertTrue(denied.what().contains("save main.rbis"));
        assertTrue(denied.technical().contains("AccessDeniedException"), "details are kept for Copy details");
        assertFalse(denied.what().contains("Exception"), "no raw exception names in the headline");

        assertEquals("File not found", FriendlyError.from("open", new NoSuchFileException("/x/y.rbis")).title());
        assertEquals("The file is in use", FriendlyError.from("save", new FileSystemException("a.rbis", null,
            "The process cannot access the file because it is being used by another process")).title());
        assertEquals("This isn't a readable crate", FriendlyError.from("open demo.rbicrate", new ZipException("zip END header not found")).title());
        assertEquals("The disk is full", FriendlyError.from("save", new IOException("No space left on device")).title());
    }

    @Test void graphicsFailuresOfferTheCpuPreview() {
        var gl = FriendlyError.from("start the 3D viewport", new IllegalStateException("Unable to create OpenGL context"));
        assertEquals(FriendlyError.FIX_CPU_PREVIEW, gl.fixId());
        assertEquals("Switch to CPU Preview", gl.fixLabel());
        assertEquals(FriendlyError.FIX_CPU_PREVIEW, FriendlyError.from("draw", new UnsatisfiedLinkError("liblwjgl.so")).fixId());
    }

    @Test void syntaxErrorsPointAtTheLine() {
        var syntax = FriendlyError.from("open level.rbinbt", new IllegalArgumentException("Expected ';' at line 3, column 9 (offset 40)"));
        assertEquals(FriendlyError.FIX_REPAIR_RBINBT, syntax.fixId());
        assertTrue(syntax.what().contains("line 3"));
    }

    @Test void unknownErrorsStillReadAsSentences() {
        var other = FriendlyError.from("export", new RuntimeException());
        assertEquals("Could not export", other.title());
        assertFalse(other.hasFix());
        var blank = FriendlyError.from(null, null);
        assertNotNull(blank.title());
        assertEquals("", blank.technical());
    }
}
