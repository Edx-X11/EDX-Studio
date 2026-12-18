package xyz.etworks.studio.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkspaceStateTest {
    @Test void profileChangesMoveToAnAvailableWorkspaceAndStopPlay() {
        var state = new WorkspaceState();
        state.selectProfile(ProjectHub.ProjectProfile.GAME_3D);
        state.selectWorkspace(WorkspaceState.Workspace.HAMMER_WORLD);
        state.setPlaying(true);
        var next = state.selectProfile(ProjectHub.ProjectProfile.CODE_ONLY);
        assertEquals(WorkspaceState.Workspace.CODE_AI, next.workspace());
        assertFalse(next.playing());
        assertThrows(IllegalArgumentException.class, () -> state.selectWorkspace(WorkspaceState.Workspace.HAMMER_WORLD));
    }
    @Test void themeCanToggleWithoutChangingProfile() {
        var state = new WorkspaceState();
        assertFalse(state.toggleTheme().darkTheme());
        assertEquals(ProjectHub.ProjectProfile.CODE_ONLY, state.snapshot().profile());
    }
}
