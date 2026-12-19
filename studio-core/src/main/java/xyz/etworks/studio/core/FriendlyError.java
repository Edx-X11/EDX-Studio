package xyz.etworks.studio.core;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.util.Locale;
import java.util.Objects;
import java.util.zip.ZipException;

/**
 * A plain-English explanation of a failure: what happened, why, and the one-click fix.
 * The raw technical text is kept separately for a "Copy details" button, never shown first.
 */
public record FriendlyError(String title, String what, String why, String fixLabel, String fixId, String technical) {
    public static final String FIX_CPU_PREVIEW = EnvironmentDoctor.FIX_CPU_PREVIEW;
    public static final String FIX_LOCATE_RBIS = EnvironmentDoctor.FIX_LOCATE_RBIS;
    public static final String FIX_CHOOSE_FOLDER = EnvironmentDoctor.FIX_CHOOSE_PROJECT;
    public static final String FIX_REPAIR_RBINBT = "repair-rbinbt";
    public static final String FIX_RETRY = "retry";

    public FriendlyError {
        title = Objects.requireNonNullElse(title, "Something went wrong");
        what = Objects.requireNonNullElse(what, "");
        why = Objects.requireNonNullElse(why, "");
        fixLabel = Objects.requireNonNullElse(fixLabel, "");
        fixId = Objects.requireNonNullElse(fixId, "");
        technical = Objects.requireNonNullElse(technical, "");
    }

    public boolean hasFix() { return !fixId.isEmpty(); }

    public static FriendlyError of(String title, String what, String why, String fixLabel, String fixId) {
        return new FriendlyError(title, what, why, fixLabel, fixId, "");
    }

    /**
     * Explains {@code failure} in the context of {@code action} (for example "save the script").
     */
    public static FriendlyError from(String action, Throwable failure) {
        String doing = action == null || action.isBlank() ? "finish that action" : action;
        String technical = technical(failure);
        Throwable root = rootCause(failure);
        String message = root == null || root.getMessage() == null ? "" : root.getMessage();
        String lower = message.toLowerCase(Locale.ROOT);
        String target = root instanceof FileSystemException fs && fs.getFile() != null ? fs.getFile() : "";

        if (root instanceof AccessDeniedException || lower.contains("permission denied") || lower.contains("access is denied")) {
            return new FriendlyError("No permission to write there",
                "EDX-Studio could not " + doing + (target.isEmpty() ? "." : ": " + target),
                "The folder is read-only or protected by the operating system (for example Program Files, or a synced folder that is offline).",
                "Choose another folder", FIX_CHOOSE_FOLDER, technical);
        }
        if (lower.contains("being used by another process") || lower.contains("locked")) {
            return new FriendlyError("The file is in use",
                "EDX-Studio could not " + doing + (target.isEmpty() ? "." : ": " + target),
                "Another program has the file open. Close it (or wait for a sync client to finish) and try again.",
                "Try again", FIX_RETRY, technical);
        }
        if (root instanceof NoSuchFileException) {
            return new FriendlyError("File not found",
                "EDX-Studio could not " + doing + ": " + (target.isEmpty() ? message : target) + " is missing.",
                "It may have been moved, renamed or deleted outside EDX-Studio.",
                "Choose another folder", FIX_CHOOSE_FOLDER, technical);
        }
        if (root instanceof FileAlreadyExistsException || root instanceof DirectoryNotEmptyException) {
            return new FriendlyError("Something is already there",
                "EDX-Studio could not " + doing + ": " + (target.isEmpty() ? message : target) + " already exists.",
                "EDX-Studio never overwrites files without asking. Pick a new name or folder.",
                "Choose another folder", FIX_CHOOSE_FOLDER, technical);
        }
        if (lower.contains("no space left") || lower.contains("not enough space") || lower.contains("disk full")) {
            return new FriendlyError("The disk is full",
                "EDX-Studio could not " + doing + ".",
                "There is not enough free space on the drive. Free some space and try again.",
                "Try again", FIX_RETRY, technical);
        }
        if (root instanceof ZipException || lower.contains("zip end header") || lower.contains("invalid crate")) {
            return new FriendlyError("This isn't a readable crate",
                "EDX-Studio could not " + doing + ".",
                "The .rbicrate/.zip file is damaged or incomplete, often from an interrupted download or copy.",
                "", "", technical);
        }
        if (root instanceof OutOfMemoryError) {
            return new FriendlyError("EDX-Studio ran out of memory",
                "EDX-Studio could not " + doing + ".",
                "The task needed more memory than Java was given. Close other large worlds, lower the bake quality, or start with -Xmx6G.",
                "", "", technical);
        }
        if (root instanceof LinkageError || lower.contains("opengl") || lower.contains("glcapabilities")
                || lower.contains("pixel format") || lower.contains("vulkan")) {
            return new FriendlyError("3D graphics are not available",
                "EDX-Studio could not " + doing + ".",
                "This computer, VM or remote session did not provide OpenGL 3.3. Everything else keeps working; the scene can use the CPU preview.",
                "Switch to CPU Preview", FIX_CPU_PREVIEW, technical);
        }
        if (root instanceof IllegalArgumentException && (lower.contains("line ") || lower.contains("offset"))) {
            return new FriendlyError("Syntax problem",
                "EDX-Studio could not " + doing + ": " + message,
                "The text does not follow the rbinbt format: rbinbt \"id\" { \"name\": type = value; }",
                "Show the problem line", FIX_REPAIR_RBINBT, technical);
        }
        return new FriendlyError("Could not " + doing,
            message.isBlank() ? "EDX-Studio could not " + doing + "." : message,
            "An unexpected " + (root == null ? "error" : root.getClass().getSimpleName()) + " occurred. Copy the details if you report it.",
            "", "", technical);
    }

    static Throwable rootCause(Throwable failure) {
        Throwable current = failure;
        int guard = 0;
        while (current != null && current.getCause() != null && current.getCause() != current && guard++ < 16) {
            current = current.getCause();
        }
        return current;
    }

    private static String technical(Throwable failure) {
        if (failure == null) return "";
        StringWriter out = new StringWriter();
        failure.printStackTrace(new PrintWriter(out));
        return out.toString();
    }
}
