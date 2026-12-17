package xyz.etworks.studio.core;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;

public final class ProjectHub {
    public enum Workspace { CODE_AI, HAMMER_WORLD, MODELER_VOXEL, QUEST_LOGIC, KERNEL_OS }

    public enum ProjectProfile {
        CODE_ONLY(false, Set.of(Workspace.CODE_AI)),
        APP_UI(false, Set.of(Workspace.CODE_AI)),
        KERNEL_OS(false, Set.of(Workspace.CODE_AI, Workspace.KERNEL_OS)),
        GAME_3D(true, Set.of(Workspace.CODE_AI, Workspace.HAMMER_WORLD,
            Workspace.MODELER_VOXEL, Workspace.QUEST_LOGIC)),
        MODDING(true, Set.of(Workspace.CODE_AI, Workspace.MODELER_VOXEL,
            Workspace.QUEST_LOGIC)),
        ALL_IN_ONE(true, EnumSet.allOf(Workspace.class));

        public final boolean initializes3dRenderer;
        public final Set<Workspace> activeWorkspaces;

        ProjectProfile(boolean renderer, Set<Workspace> workspaces) {
            initializes3dRenderer = renderer;
            activeWorkspaces = Set.copyOf(workspaces);
        }
    }

    public record StudioSession(
        String projectName,
        Path projectPath,
        ProjectProfile profile,
        StudioTheme theme
    ) {}

    public static StudioSession openProject(
        String name, Path path, ProjectProfile profile, boolean darkTheme
    ) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Project name is required");
        if (path == null) throw new IllegalArgumentException("Project path is required");
        if (profile == null) throw new IllegalArgumentException("Project profile is required");
        return new StudioSession(name, path, profile, darkTheme ? StudioTheme.ROSE_DARK : StudioTheme.ROSE_DAWN);
    }
}
