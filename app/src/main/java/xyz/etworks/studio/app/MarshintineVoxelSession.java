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
import xyz.etworks.studio.viewport.VoxelWorldView;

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
final class MarshintineVoxelSession implements VoxelWorldView.World {
    /** Chunks made before play starts, around the spawn. */
    private static final int GENERATION_RADIUS = 1;
    /** Chunks kept loaded around the player while playing; more are made as they walk. */
    private static final int VIEW_RADIUS = 3;

    private final VoxelChunkEngine generator = new VoxelChunkEngine();
    private final VoxelWorldSaveManager saveManager = new VoxelWorldSaveManager();
    private final VoxelLightPropagator lightPropagator = new VoxelLightPropagator();
    private final VoxelMobAiEngine mobAi = new VoxelMobAiEngine(0x4D415253L);
    private final VoxelSoundEngine sound = new VoxelSoundEngine();
    private final Map<Long, VoxelChunk> chunks = new LinkedHashMap<>();
    private final Map<Long, VoxelLightPropagator.ChunkLightMap> lightMaps = new HashMap<>();
    private final Set<Long> unsavedChunks = new HashSet<>();
    private final Map<Long, VoxelChunkEngine.ChunkMesh> meshes = new HashMap<>();
    private final VoxelChunkEngine.WorldBlocks worldBlocks = this::blockAt;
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
        if (!Files.isRegularFile(this.saveFile)) chooseSpawnOnLand();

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

    /** The block at a world position; air where no chunk is loaded. */
    int blockAt(int worldX, int y, int worldZ) {
        if (y < 0 || y >= VoxelChunkEngine.CHUNK_HEIGHT) return VoxelChunkEngine.BLOCK_AIR;
        VoxelChunk chunk = chunks.get(chunkKey(Math.floorDiv(worldX, VoxelChunkEngine.CHUNK_WIDTH),
                Math.floorDiv(worldZ, VoxelChunkEngine.CHUNK_DEPTH)));
        return chunk == null ? VoxelChunkEngine.BLOCK_AIR
                : chunk.getBlock(Math.floorMod(worldX, VoxelChunkEngine.CHUNK_WIDTH), y,
                        Math.floorMod(worldZ, VoxelChunkEngine.CHUNK_DEPTH));
    }

    /** The highest block in a column, or -1 when the column is empty. */
    private int topBlockY(int worldX, int worldZ) {
        for (int y = VoxelChunkEngine.CHUNK_HEIGHT - 2; y >= 1; y--) {
            if (blockAt(worldX, y, worldZ) != VoxelChunkEngine.BLOCK_AIR) return y;
        }
        return -1;
    }

    /**
     * A new world starts the player standing on dry land with open sky above, as near the middle
     * as there is any: never at the bottom of a loch.
     */
    private void chooseSpawnOnLand() {
        int reach = GENERATION_RADIUS * VoxelChunkEngine.CHUNK_WIDTH + VoxelChunkEngine.CHUNK_WIDTH - 1;
        int bestDistance = Integer.MAX_VALUE;
        for (int x = -reach + 15; x <= reach; x++) {
            for (int z = -reach + 15; z <= reach; z++) {
                int distance = Math.abs(x - 8) + Math.abs(z - 8);
                if (distance >= bestDistance) continue;
                int top = topBlockY(x, z);
                if (top < 1 || blockAt(x, top, z) == VoxelChunkEngine.BLOCK_WATER) continue;
                bestDistance = distance;
                spawnX = x;
                spawnY = top + 1;
                spawnZ = z;
            }
        }
        if (bestDistance == Integer.MAX_VALUE) {
            // all water: stand on the surface of it
            spawnY = Math.max(1, topBlockY(8, 8)) + 1;
        }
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
        loadOneChunkNearPlayer();
        player.tick(dt, forward, backward, left, right, jump, sprint, chunkLookup);
        if (player.getY() < -24) {
            // fell out of the world: back to the start
            player.teleport(spawnX + 0.5, spawnY, spawnZ + 0.5);
        }
        mobAi.tickAll(dt, 12.0, player.getX(), player.getY(), player.getZ(),
                player.getSelectedBlock() == VoxelChunkEngine.BLOCK_ROSE_GRASS, chunkLookup);
        refreshLighting();
    }

    void look(float deltaYaw, float deltaPitch) { player.look(deltaYaw, deltaPitch); }
    void selectSlot(int slot) { player.selectSlot(slot); sound.play(VoxelSoundEngine.Sfx.UI_CLICK); }
    void selectNextSlot(int delta) { player.selectNextSlot(delta); sound.play(VoxelSoundEngine.Sfx.UI_CLICK); }
    boolean breakBlock() { return edited(player.breakTargetedBlock(VoxelPlayerController.REACH, chunkLookup)); }
    boolean placeBlock() { return edited(player.placeSelectedBlock(VoxelPlayerController.REACH, chunkLookup)); }

    /** A block changed: the chunks are drawn again from their blocks (cheap: a few milliseconds each). */
    private boolean edited(boolean changed) {
        if (changed) meshes.clear();
        return changed;
    }

    /**
     * Makes the nearest missing chunk within sight of the player, one per call, so walking never
     * reaches the edge of the world and no frame waits for more than one chunk.
     */
    private void loadOneChunkNearPlayer() {
        int pcx = Math.floorDiv((int) Math.floor(player.getX()), VoxelChunkEngine.CHUNK_WIDTH);
        int pcz = Math.floorDiv((int) Math.floor(player.getZ()), VoxelChunkEngine.CHUNK_DEPTH);
        long best = 0;
        int bestDistance = Integer.MAX_VALUE, bestX = 0, bestZ = 0;
        for (int cz = pcz - VIEW_RADIUS; cz <= pcz + VIEW_RADIUS; cz++) {
            for (int cx = pcx - VIEW_RADIUS; cx <= pcx + VIEW_RADIUS; cx++) {
                int distance = Math.max(Math.abs(cx - pcx), Math.abs(cz - pcz));
                long key = chunkKey(cx, cz);
                if (distance < bestDistance && !chunks.containsKey(key)) {
                    bestDistance = distance;
                    best = key;
                    bestX = cx;
                    bestZ = cz;
                }
            }
        }
        if (bestDistance == Integer.MAX_VALUE) return;
        chunks.put(best, new VoxelChunk(generator.generateChunk(seed, bestX, bestZ)));
        // the neighbours' faces along the new chunk's edges are hidden now
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) meshes.remove(chunkKey(bestX + d[0], bestZ + d[1]));
    }

    // --- what the play view draws ---------------------------------------------------------------

    @Override public java.util.Collection<VoxelChunkEngine.ChunkMesh> meshes() {
        int pcx = Math.floorDiv((int) Math.floor(player.getX()), VoxelChunkEngine.CHUNK_WIDTH);
        int pcz = Math.floorDiv((int) Math.floor(player.getZ()), VoxelChunkEngine.CHUNK_DEPTH);
        List<VoxelChunkEngine.ChunkMesh> visible = new ArrayList<>();
        for (var entry : chunks.entrySet()) {
            VoxelChunk chunk = entry.getValue();
            if (Math.abs(chunk.chunkX() - pcx) > VIEW_RADIUS + 1 || Math.abs(chunk.chunkZ() - pcz) > VIEW_RADIUS + 1) continue;
            visible.add(meshes.computeIfAbsent(entry.getKey(), key -> generator.greedyMesh(chunk.data(), season, worldBlocks)));
        }
        return visible;
    }

    @Override public xyz.etworks.studio.viewport.VoxelSoftwareRenderer.Camera camera() {
        return new xyz.etworks.studio.viewport.VoxelSoftwareRenderer.Camera(
                player.getX(), player.getY() + VoxelPlayerController.EYE_HEIGHT, player.getZ(),
                player.getYawDeg(), player.getPitchDeg(), 75f);
    }

    @Override public java.util.Optional<VoxelPlayerController.RaycastHit> target() {
        return player.raycastBlock(VoxelPlayerController.REACH, chunkLookup);
    }

    @Override public List<xyz.etworks.studio.viewport.VoxelSoftwareRenderer.Box> mobs() {
        List<xyz.etworks.studio.viewport.VoxelSoftwareRenderer.Box> boxes = new ArrayList<>();
        for (MobEntity mob : mobAi.getMobs()) {
            boolean villager = mob.archetype == MobArchetype.VILLAGER;
            double half = villager ? 0.3 : 0.45, height = villager ? 1.8 : 0.9;
            boxes.add(new xyz.etworks.studio.viewport.VoxelSoftwareRenderer.Box(
                    mob.x - half, mob.y, mob.z - half, mob.x + half, mob.y + height, mob.z + half,
                    villager ? 0xC084FC : mob.archetype == MobArchetype.WOOL_BAA ? 0xF5F0E6 : 0xF2994A));
        }
        return boxes;
    }

    @Override public List<String> hotbarNames() { return player.hotbarNames(); }

    @Override public int[] hotbarColors() {
        int[] blocks = player.hotbarBlocks();
        int[] colors = new int[blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            // the last slot is grass in its autumn colour
            colors[i] = VoxelChunkEngine.blockColorRgb(blocks[i], i == blocks.length - 1 ? Season.AUTUMN : season);
        }
        return colors;
    }

    @Override public int selectedSlot() { return player.getSelectedSlot(); }

    @Override public String statusLine() {
        return String.format("%s  ·  X %.0f  Y %.0f  Z %.0f", levelName, player.getX(), player.getY(), player.getZ());
    }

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
