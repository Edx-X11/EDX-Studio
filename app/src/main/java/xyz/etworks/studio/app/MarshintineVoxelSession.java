package xyz.etworks.studio.app;

import xyz.etworks.studio.tools.VoxelSoundEngine;
import xyz.etworks.studio.tools.VoxelWorldSaveManager;
import xyz.etworks.studio.viewport.VoxelChunkEngine;
import xyz.etworks.studio.viewport.VoxelChunkEngine.ChunkData;
import xyz.etworks.studio.viewport.VoxelChunkEngine.Season;
import xyz.etworks.studio.viewport.VoxelChunkEngine.VoxelChunk;
import xyz.etworks.studio.viewport.VoxelLightPropagator;
import xyz.etworks.studio.viewport.VoxelMobAiEngine;
import xyz.etworks.studio.viewport.VoxelMobAiEngine.MobArchetype;
import xyz.etworks.studio.viewport.VoxelMobAiEngine.MobEntity;
import xyz.etworks.studio.viewport.VoxelMobAiEngine.VillagerProfession;
import xyz.etworks.studio.viewport.VoxelPlayerController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * Headless-safe Marshintine play session. Chunk generation, physics, lighting, mob goals, and
 * region saving are pure CPU work; no OpenGL context or audio device is required to construct it.
 */
final class MarshintineVoxelSession {
    private static final int GENERATION_RADIUS = 1;

    private final VoxelChunkEngine generator = new VoxelChunkEngine();
    private final VoxelWorldSaveManager saveManager = new VoxelWorldSaveManager();
    private final VoxelLightPropagator lightPropagator = new VoxelLightPropagator();
    private final VoxelMobAiEngine mobAi = new VoxelMobAiEngine(0x4D415253L);
    private final VoxelSoundEngine sound = new VoxelSoundEngine();
    private final Map<Long, VoxelChunk> chunks = new LinkedHashMap<>();
    private final Map<Long, VoxelLightPropagator.ChunkLightMap> lightMaps = new HashMap<>();
    private final Set<Long> unsavedChunks = new HashSet<>();
    private final BiFunction<Integer, Integer, VoxelChunk> chunkLookup = (cx, cz) -> chunks.get(chunkKey(cx, cz));
    private final VoxelPlayerController player;
    private final Path saveFile;

    private String levelName = "Marshintine Highland Alpha";
    private long seed;
    private Season season = Season.SPRING;
    private int spawnX = 8;
    private int spawnY = 70;
    private int spawnZ = 8;

    MarshintineVoxelSession(Path saveFile, long seed, Season season) throws IOException {
        this.saveFile = saveFile.toAbsolutePath().normalize();
        this.seed = seed;
        this.season = season == null ? Season.SPRING : season;

        if (Files.isRegularFile(this.saveFile)) {
            VoxelWorldSaveManager.WorldSave saved = saveManager.load(this.saveFile);
            this.levelName = saved.levelName();
            this.seed = saved.seed();
            this.season = saved.season();
            this.spawnX = saved.spawnX();
            this.spawnY = Math.max(1, Math.min(VoxelChunkEngine.CHUNK_HEIGHT - 2, saved.spawnY()));
            this.spawnZ = saved.spawnZ();
            for (ChunkData data : saved.chunks()) {
                chunks.put(chunkKey(data.chunkX(), data.chunkZ()), new VoxelChunk(data));
            }
        }
        ensureSpawnArea();
        if (!Files.isRegularFile(this.saveFile)) {
            this.spawnY = findSurfaceY(0, 0, 8, 8);
        }

        this.player = new VoxelPlayerController(spawnX + 0.5, spawnY, spawnZ + 0.5);
        this.player.setFeedbackListener(feedback -> {
            switch (feedback.kind()) {
                case BLOCK_BREAK -> sound.play(VoxelSoundEngine.Sfx.BLOCK_BREAK);
                case BLOCK_PLACE -> sound.play(feedback.blockId() == VoxelChunkEngine.BLOCK_ROSE_CRYSTAL
                        ? VoxelSoundEngine.Sfx.ROSE_CRYSTAL_CHIME : VoxelSoundEngine.Sfx.BLOCK_PLACE);
                case PLAYER_JUMP -> sound.play(VoxelSoundEngine.Sfx.PLAYER_JUMP);
            }
        });
        spawnStarterMobs();
        refreshLighting();
    }

    Path saveFile() { return saveFile; }

    VoxelPlayerController player() { return player; }

    private void ensureSpawnArea() {
        for (int cz = -GENERATION_RADIUS; cz <= GENERATION_RADIUS; cz++) {
            for (int cx = -GENERATION_RADIUS; cx <= GENERATION_RADIUS; cx++) {
                long key = chunkKey(cx, cz);
                if (!chunks.containsKey(key)) {
                    chunks.put(key, new VoxelChunk(generator.generateChunk(seed, cx, cz)));
                }
            }
        }
    }

    private int findSurfaceY(int chunkX, int chunkZ, int localX, int localZ) {
        VoxelChunk chunk = chunks.get(chunkKey(chunkX, chunkZ));
        if (chunk == null) return 70;
        for (int y = VoxelChunkEngine.CHUNK_HEIGHT - 2; y >= 1; y--) {
            int block = chunk.getBlock(localX, y, localZ);
            if (block != VoxelChunkEngine.BLOCK_AIR && block != VoxelChunkEngine.BLOCK_WATER) return y + 1;
        }
        return 70;
    }

    private void spawnStarterMobs() {
        MobEntity sheep = new MobEntity("marshintine:wool_baa_0", MobArchetype.WOOL_BAA,
                spawnX + 6.5, spawnY, spawnZ + 4.5);
        MobEntity villager = new MobEntity("marshintine:glassmaker_0", MobArchetype.VILLAGER,
                spawnX - 4.5, spawnY, spawnZ + 5.5);
        villager.assignProfession(VillagerProfession.GLASSMAKER);
        villager.claimedBedPos = new int[]{spawnX + 2, spawnY, spawnZ + 2};
        villager.claimedJobPoiPos = new int[]{spawnX - 3, spawnY, spawnZ + 6};
        mobAi.spawnMob(sheep);
        mobAi.spawnMob(villager);
    }

    private void refreshLighting() {
        for (var entry : chunks.entrySet()) {
            VoxelChunk chunk = entry.getValue();
            if (!lightMaps.containsKey(entry.getKey()) || chunk.isDirty()) {
                lightMaps.put(entry.getKey(), lightPropagator.computeChunkLighting(chunk));
                unsavedChunks.add(entry.getKey());
                chunk.markClean();
            }
        }
    }

    void tick(double dt, boolean forward, boolean backward, boolean left, boolean right,
              boolean jump, boolean sprint) {
        player.tick(dt, forward, backward, left, right, jump, sprint, chunkLookup);
        mobAi.tickAll(dt, 12.0, player.getX(), player.getY(), player.getZ(),
                player.getSelectedBlock() == VoxelChunkEngine.BLOCK_ROSE_GRASS, chunkLookup);
        refreshLighting();
    }

    void look(float deltaYaw, float deltaPitch) { player.look(deltaYaw, deltaPitch); }
    void selectSlot(int slot) { player.selectSlot(slot); sound.play(VoxelSoundEngine.Sfx.UI_CLICK); }
    void selectNextSlot(int delta) { player.selectNextSlot(delta); sound.play(VoxelSoundEngine.Sfx.UI_CLICK); }
    boolean breakBlock() { return player.breakTargetedBlock(VoxelPlayerController.REACH, chunkLookup); }
    boolean placeBlock() { return player.placeSelectedBlock(VoxelPlayerController.REACH, chunkLookup); }

    /** Writes modified chunks into the region crate, preserving chunks already stored there. */
    int save() throws IOException {
        if (unsavedChunks.isEmpty() && Files.isRegularFile(saveFile)) return 0;

        Map<Long, ChunkData> merged = new LinkedHashMap<>();
        if (Files.isRegularFile(saveFile)) {
            for (ChunkData data : saveManager.load(saveFile).chunks()) {
                merged.put(chunkKey(data.chunkX(), data.chunkZ()), data);
            }
        }
        for (Long key : unsavedChunks) {
            VoxelChunk chunk = chunks.get(key);
            if (chunk != null) merged.put(key, chunk.data());
        }
        if (merged.isEmpty()) {
            for (var entry : chunks.entrySet()) merged.put(entry.getKey(), entry.getValue().data());
        }

        Files.createDirectories(saveFile.toAbsolutePath().getParent());
        List<ChunkData> savedChunks = new ArrayList<>(merged.values());
        saveManager.save(new VoxelWorldSaveManager.WorldSave(
                levelName, seed, season, spawnX, spawnY, spawnZ, savedChunks), saveFile);
        int dirtyCount = unsavedChunks.size();
        unsavedChunks.clear();
        return dirtyCount;
    }

    int unsavedChunkCount() { return unsavedChunks.size(); }

    String hudText() {
        VoxelLightPropagator.ChunkLightMap light = lightMaps.get(chunkKey(
                (int) Math.floor(player.getX()), (int) Math.floor(player.getZ())));
        int localX = Math.floorMod((int) Math.floor(player.getX()), VoxelChunkEngine.CHUNK_WIDTH);
        int localY = Math.max(0, Math.min(VoxelChunkEngine.CHUNK_HEIGHT - 1, (int) Math.floor(player.getY())));
        int localZ = Math.floorMod((int) Math.floor(player.getZ()), VoxelChunkEngine.CHUNK_DEPTH);
        int blockLight = light == null ? 0 : light.getBlockLight(localX, localY, localZ);
        String mobGoal = mobAi.getMobs().isEmpty() ? "none" : mobAi.getMobs().get(0).activeGoalName;
        return String.format(
                "MARSHINTINE · %s · X %.1f Y %.1f Z %.1f · %s · %d chunks · %d unsaved · light %d · mob %s",
                player.getSelectedBlockName(), player.getX(), player.getY(), player.getZ(),
                player.isOnGround() ? "grounded" : "airborne", chunks.size(), unsavedChunks.size(),
                blockLight, mobGoal);
    }

    private static long chunkKey(int cx, int cz) {
        return (((long) cx) << 32) ^ (cz & 0xFFFFFFFFL);
    }
}
