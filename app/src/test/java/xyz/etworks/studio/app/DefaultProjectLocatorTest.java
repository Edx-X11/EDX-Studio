package xyz.etworks.studio.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DefaultProjectLocatorTest {
    @TempDir Path temp;

    @Test void copiesEveryBundledTemplateFileIntoAFolderWithSpaces() throws Exception {
        Path target = temp.resolve("My Games/first game");
        DefaultProjectLocator.copyTemplateInto(target, true);
        for (String file : DefaultProjectLocator.FILES) {
            assertTrue(Files.isRegularFile(target.resolve(file)), file);
            assertTrue(Files.size(target.resolve(file)) > 0, file);
        }
    }

    @Test void neverOverwritesTheUsersEdits() throws Exception {
        Path target = temp.resolve("starter");
        DefaultProjectLocator.copyTemplateInto(target, false);
        Path scene = target.resolve("scenes/main_world.rbis");
        Files.writeString(scene, "// my edits\n");
        DefaultProjectLocator.copyTemplateInto(target, false);
        assertEquals("// my edits\n", Files.readString(scene));
        assertThrows(DirectoryNotEmptyException.class, () -> DefaultProjectLocator.copyTemplateInto(target, true));
    }

    @Test void picksTheNextFreeFolderName() throws Exception {
        assertEquals(temp.resolve("game"), DefaultProjectLocator.nextFreeFolder(temp, "game"));
        Files.createDirectories(temp.resolve("game"));
        Files.createDirectories(temp.resolve("game-2"));
        assertEquals(temp.resolve("game-3"), DefaultProjectLocator.nextFreeFolder(temp, "game"));
    }

    @Test void findsTheCheckoutTemplateFromSubfolders() throws Exception {
        Path root = temp.resolve("checkout");
        DefaultProjectLocator.copyTemplateInto(root.resolve("templates/first-game"), true);
        Path nested = Files.createDirectories(root.resolve("app/build"));
        assertEquals(root.resolve("templates/first-game").normalize(), DefaultProjectLocator.findCheckoutTemplate(nested));
        assertNull(DefaultProjectLocator.findCheckoutTemplate(temp.resolve("elsewhere")));
    }
}
