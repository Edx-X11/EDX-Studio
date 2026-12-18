package xyz.etworks.studio.core;

import java.util.Objects;

/** UI-independent state transitions shared by workspace navigation and tests. */
public final class WorkspaceState {
    public enum Workspace { CODE_AI, HAMMER_WORLD, MODELER_VOXEL, QUEST_LOGIC, KERNEL_OS }
    public record Snapshot(ProjectHub.ProjectProfile profile, Workspace workspace,
                           boolean playing, boolean darkTheme) {}

    private Snapshot snapshot = new Snapshot(ProjectHub.ProjectProfile.CODE_ONLY, Workspace.CODE_AI, false, true);

    public synchronized Snapshot snapshot() { return snapshot; }

    public synchronized Snapshot selectProfile(ProjectHub.ProjectProfile profile) {
        Objects.requireNonNull(profile, "profile");
        Workspace next = snapshot.workspace();
        if (!isAvailable(profile, next)) next = firstAvailable(profile);
        snapshot = new Snapshot(profile, next, false, snapshot.darkTheme());
        return snapshot;
    }

    public synchronized Snapshot selectWorkspace(Workspace workspace) {
        Objects.requireNonNull(workspace, "workspace");
        if (!isAvailable(snapshot.profile(), workspace))
            throw new IllegalArgumentException("Workspace is not enabled for " + snapshot.profile().id);
        snapshot = new Snapshot(snapshot.profile(), workspace, snapshot.playing(), snapshot.darkTheme());
        return snapshot;
    }

    public synchronized Snapshot setPlaying(boolean playing) {
        snapshot = new Snapshot(snapshot.profile(), snapshot.workspace(), playing, snapshot.darkTheme());
        return snapshot;
    }

    public synchronized Snapshot toggleTheme() {
        snapshot = new Snapshot(snapshot.profile(), snapshot.workspace(), snapshot.playing(), !snapshot.darkTheme());
        return snapshot;
    }

    private static boolean isAvailable(ProjectHub.ProjectProfile profile, Workspace workspace) {
        return switch (workspace) {
            case CODE_AI -> true;
            case HAMMER_WORLD -> profile == ProjectHub.ProjectProfile.GAME_3D || profile == ProjectHub.ProjectProfile.ALL_IN_ONE;
            case MODELER_VOXEL, QUEST_LOGIC -> profile == ProjectHub.ProjectProfile.GAME_3D
                || profile == ProjectHub.ProjectProfile.MODDING || profile == ProjectHub.ProjectProfile.ALL_IN_ONE;
            case KERNEL_OS -> profile == ProjectHub.ProjectProfile.KERNEL_OS || profile == ProjectHub.ProjectProfile.ALL_IN_ONE;
        };
    }

    private static Workspace firstAvailable(ProjectHub.ProjectProfile profile) {
        for (Workspace workspace : Workspace.values()) if (isAvailable(profile, workspace)) return workspace;
        return Workspace.CODE_AI;
    }
}
