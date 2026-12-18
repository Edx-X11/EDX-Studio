package xyz.etworks.studio.app;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import xyz.etworks.studio.core.ProjectHub;

import javax.swing.*;
import java.awt.*;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class StudioMainWindowTest {
    @TempDir
    Path temp;

    @Test
    void constructsForCodeOnlyAndAllInOneProfiles() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "UI construction test requires a display");

        for (ProjectHub.ProjectProfile profile : new ProjectHub.ProjectProfile[] {
                ProjectHub.ProjectProfile.CODE_ONLY,
                ProjectHub.ProjectProfile.ALL_IN_ONE
        }) {
            Path project = temp.resolve(profile.name().toLowerCase());
            Files.createDirectories(project.resolve("scenes"));
            Files.writeString(project.resolve("scenes/main_world.rbis"), "// RBIScript\n@server\nfn main() {\n}\n");

            AtomicReference<StudioMainWindow> ref = new AtomicReference<>();
            AtomicReference<Throwable> error = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ref.set(new StudioMainWindow(project, profile));
                } catch (Throwable t) {
                    error.set(t);
                }
            });
            if (error.get() != null) {
                throw new AssertionError("StudioMainWindow failed to construct for profile " + profile, error.get());
            }
            assertNotNull(ref.get(), "window should construct for " + profile);

            SwingUtilities.invokeAndWait(() -> {
                try {
                    Method close = StudioMainWindow.class.getDeclaredMethod("close");
                    close.setAccessible(true);
                    close.invoke(ref.get());
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException("Failed to close StudioMainWindow for " + profile, e);
                }
            });
        }
    }
}
