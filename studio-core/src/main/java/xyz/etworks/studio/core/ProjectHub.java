package xyz.etworks.studio.core;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;

public final class ProjectHub {
    public enum Workspace { CODE_AI, HAMMER_WORLD, MODELER_VOXEL, QUEST_LOGIC, KERNEL_OS, TEXTURE_2D }

    public enum ProjectProfile {
        CODE_ONLY("code_only", false, Set.of(Workspace.CODE_AI)),
        APP_UI("app_ui", false, Set.of(Workspace.CODE_AI)),
        KERNEL_OS("kernel_os", false, Set.of(Workspace.CODE_AI, Workspace.KERNEL_OS)),
        GAME_3D("game_3d", true, Set.of(Workspace.CODE_AI, Workspace.HAMMER_WORLD,
            Workspace.MODELER_VOXEL, Workspace.QUEST_LOGIC, Workspace.TEXTURE_2D)),
        MODDING("modding", true, Set.of(Workspace.CODE_AI, Workspace.MODELER_VOXEL,
            Workspace.QUEST_LOGIC, Workspace.TEXTURE_2D)),
        ALL_IN_ONE("all", true, EnumSet.allOf(Workspace.class));

        public final String id;
        public final boolean initializes3dRenderer;
        public final Set<Workspace> activeWorkspaces;

        ProjectProfile(String id, boolean renderer, Set<Workspace> workspaces) {
            this.id = id;
            initializes3dRenderer = renderer;
            activeWorkspaces = Set.copyOf(workspaces);
        }

        public static ProjectProfile fromId(String id) {
            if (id == null) throw new IllegalArgumentException("Project profile is required");
            String normalized = id.startsWith(":") ? id.substring(1) : id;
            for (ProjectProfile profile : values()) {
                if (profile.id.equals(normalized)) return profile;
            }
            throw new IllegalArgumentException("Unknown project profile: " + id);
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
