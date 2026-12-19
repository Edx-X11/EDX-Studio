package xyz.etworks.studio.app;

import xyz.etworks.studio.core.ExecutableLocator;
import xyz.etworks.studio.core.OsPlatform;

import java.awt.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Opens folders and web links on every desktop. {@link Desktop} is missing or partial on some
 * Linux/BSD window managers, so it falls back to xdg-open / open / explorer.
 */
final class DesktopActions {
    private DesktopActions() {}

    static boolean open(Path folderOrFile) {
        if (folderOrFile == null) return false;
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(folderOrFile.toFile());
                return true;
            }
        } catch (IOException | RuntimeException unsupported) {
            // Fall through to the platform opener.
        }
        return launch(folderOrFile.toAbsolutePath().toString());
    }

    static boolean browse(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return true;
            }
        } catch (IOException | RuntimeException unsupported) {
            // Fall through to the platform opener.
        }
        return launch(url);
    }

    private static boolean launch(String target) {
        OsPlatform platform = OsPlatform.current();
        List<String> command;
        if (platform.isWindows()) {
            command = List.of("explorer.exe", target);
        } else if (platform.isMac()) {
            command = List.of("/usr/bin/open", target);
        } else {
            Optional<Path> opener = new ExecutableLocator().find("xdg-open");
            if (opener.isEmpty()) return false;
            command = List.of(opener.get().toString(), target);
        }
        try {
            new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return true;
        } catch (IOException failure) {
            return false;
        }
    }
}
