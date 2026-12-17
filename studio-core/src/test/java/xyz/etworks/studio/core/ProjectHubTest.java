package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class ProjectHubTest {
    @Test
    void codeOnlyDoesNotEnableRenderer() {
        var session = ProjectHub.openProject("kernel", Path.of("kernel.rbicrate"),
            ProjectHub.ProjectProfile.CODE_ONLY, true);
        assertFalse(session.profile().initializes3dRenderer);
        assertEquals(1, session.profile().activeWorkspaces.size());
        assertEquals(StudioTheme.ROSE_DARK, session.theme());
    }

    @Test
    void allInOneAndGameEnableWorkspaces() {
        var game = ProjectHub.openProject("game", Path.of("game"), ProjectHub.ProjectProfile.GAME_3D, true);
        var all = ProjectHub.openProject("studio", Path.of("studio"), ProjectHub.ProjectProfile.ALL_IN_ONE, false);
        assertTrue(game.profile().initializes3dRenderer);
        assertTrue(all.profile().initializes3dRenderer);
        assertEquals(ProjectHub.Workspace.values().length, all.profile().activeWorkspaces.size());
        assertEquals(StudioTheme.ROSE_DAWN, all.theme());
    }

    @Test
    void parsesProjectTypeIds() {
        assertEquals(ProjectHub.ProjectProfile.CODE_ONLY, ProjectHub.ProjectProfile.fromId(":code_only"));
        assertEquals(ProjectHub.ProjectProfile.ALL_IN_ONE, ProjectHub.ProjectProfile.fromId("all"));
        assertThrows(IllegalArgumentException.class,
            () -> ProjectHub.ProjectProfile.fromId("unknown"));
    }
}
