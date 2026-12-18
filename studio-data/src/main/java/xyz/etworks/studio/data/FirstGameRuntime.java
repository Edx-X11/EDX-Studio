package xyz.etworks.studio.data;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Deterministic editor preview runtime for the bundled first-game project. */
public final class FirstGameRuntime {
    public record Snapshot(boolean playing, long ticks, int gameMinute, float playerX, float playerZ,
                           int playerHp, int score, String biome, String smithRoutine,
                           String scene, String background, String startupMessage,
                           List<String> entities, int loadedDataEntries) {}

    private final Path projectRoot;
    private final DataRegistry registry = new DataRegistry();
    private final java.util.LinkedHashSet<String> spawnedEntities = new java.util.LinkedHashSet<>();
    private final RbiProjectLoader loader = new RbiProjectLoader();
    private RbiProjectLoader.LoadedProject project;
    private boolean playing;
    private long ticks;
    private int gameMinute;
    private float playerX, playerZ;
    private int hp = 100, score;

    public FirstGameRuntime(Path projectRoot) throws IOException {
        this.projectRoot = projectRoot;
        this.project = loader.reload(projectRoot, registry);
    }

    public synchronized Snapshot start() { playing = true; return snapshot(); }
    public synchronized Snapshot stop() { playing = false; return snapshot(); }

    /** Advances one fixed editor-preview tick (one in-game minute). */
    public synchronized Snapshot tick() {
        if (playing) { ticks++; gameMinute = (gameMinute + 1) % (24 * 60); }
        return snapshot();
    }

    public synchronized void move(float dx, float dz) {
        if (!playing) return;
        playerX = Math.clamp(playerX + dx, -24f, 24f);
        playerZ = Math.clamp(playerZ + dz, -24f, 24f);
    }

    /** Simulates the mobsi anvil interaction when the player is nearby. */
    public synchronized boolean interact() {
        if (!playing || Math.abs(playerX) > 3f || Math.abs(playerZ) > 3f) return false;
        score += 10;
        return true;
    }

    public synchronized String spawnEntity(String name) {
        if(name==null||name.isBlank())throw new IllegalArgumentException("Object name is required");
        String value=name.trim();if(value.length()>96)throw new IllegalArgumentException("Object name is too long");
        spawnedEntities.add(value);return value;
    }

    public synchronized Snapshot reload() throws IOException {
        project = loader.reload(projectRoot, registry);
        return snapshot();
    }

    public DataRegistry registry() { return registry; }
    public synchronized Snapshot snapshot() {
        String biome = project.data().getOrDefault("data_biome", java.util.Map.of()).keySet().stream().findFirst().orElse("unknown");
        java.util.ArrayList<String> entities=new java.util.ArrayList<>(project.entities());entities.addAll(spawnedEntities);
        return new Snapshot(playing, ticks, gameMinute, playerX, playerZ, hp, score, biome,
            routineAt(gameMinute), project.sceneName(), project.background(), project.startupMessage(),
            List.copyOf(entities), registry.reloadCount());
    }

    private static String routineAt(int minute) {
        int hour = minute / 60;
        if (hour < 5 || hour >= 22) return "Sleeping at home";
        if (hour < 6) return "Walking to the forge";
        if (hour < 18) return "Working at the village anvil";
        if (hour < 20) return "Trading in the village square";
        return "Returning home";
    }
}
