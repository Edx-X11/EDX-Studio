package xyz.etworks.studio.viewport;

import xyz.etworks.studio.viewport.VoxelChunkEngine.VoxelChunk;

import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Deterministic, headless-safe first-person voxel controller used by Marshintine playtests.
 * No rendering, audio device, LWJGL context, or external binary is required to tick it.
 */
public final class VoxelPlayerController {

    public static final double PLAYER_HALF_WIDTH = 0.30;
    public static final double PLAYER_HEIGHT = 1.80;
    public static final double EYE_HEIGHT = 1.62;

    public static final double GRAVITY = -28.0;
    public static final double JUMP_VELOCITY = 8.8;
    public static final double WALK_SPEED = 4.6;
    public static final double SPRINT_SPEED = 6.8;
    public static final double REACH = 6.0;

    public record RaycastHit(
            int blockX, int blockY, int blockZ,
            int placeX, int placeY, int placeZ,
            short blockId,
            double distance
    ) {}

    public enum FeedbackKind { BLOCK_BREAK, BLOCK_PLACE, PLAYER_JUMP }

    public record Feedback(FeedbackKind kind, int x, int y, int z, short blockId) {}

    private final int[] hotbar = {
            VoxelChunkEngine.BLOCK_SLATE_STONE,
            VoxelChunkEngine.BLOCK_ROSE_GRASS,
            VoxelChunkEngine.BLOCK_TIMBER_LOG,
            VoxelChunkEngine.BLOCK_ROSE_CRYSTAL,
            VoxelChunkEngine.BLOCK_LOCH_WATER,
            VoxelChunkEngine.BLOCK_COBBLE,
            VoxelChunkEngine.BLOCK_GLASS_LANTERN,
            VoxelChunkEngine.BLOCK_TORCH,
            VoxelChunkEngine.BLOCK_ROSE_GRASS
    };
    private final String[] hotbarNames = {
            "Slate Stone", "Rose Grass", "Timber Log", "Rose Crystal", "Loch Water",
            "Cobble", "Glass Lantern", "Torch", "Autumn Grass"
    };
    private int selectedSlot = 0;

    private double x, y, z;
    private double vx, vy, vz;
    private float yawDeg = 0.0f;
    private float pitchDeg = 0.0f;
    private boolean onGround = false;

    private Consumer<Feedback> feedbackListener = ignored -> {};

    public VoxelPlayerController(double spawnX, double spawnY, double spawnZ) {
        this.x = spawnX;
        this.y = spawnY;
        this.z = spawnZ;
    }

    /** Optional listener for sound/HUD effects; never invoked on a background thread. */
    public void setFeedbackListener(Consumer<Feedback> listener) {
        this.feedbackListener = listener == null ? ignored -> {} : listener;
    }

    public void tick(
            double dt,
            boolean forward, boolean backward, boolean left, boolean right,
            boolean jump, boolean sprint,
            BiFunction<Integer, Integer, VoxelChunk> chunkLookup
    ) {
        Objects.requireNonNull(chunkLookup, "chunkLookup");
        double step = Math.max(0.0, Math.min(dt, 0.10));
        double speed = sprint ? SPRINT_SPEED : WALK_SPEED;
        double rad = Math.toRadians(yawDeg);
        double forwardX = -Math.sin(rad);
        double forwardZ = -Math.cos(rad);
        double rightX = Math.cos(rad);
        double rightZ = -Math.sin(rad);

        double moveX = 0.0;
        double moveZ = 0.0;
        if (forward)  { moveX += forwardX; moveZ += forwardZ; }
        if (backward) { moveX -= forwardX; moveZ -= forwardZ; }
        if (right)    { moveX += rightX;   moveZ += rightZ; }
        if (left)     { moveX -= rightX;   moveZ -= rightZ; }

        double len = Math.hypot(moveX, moveZ);
        if (len > 1e-5) {
            vx = (moveX / len) * speed;
            vz = (moveZ / len) * speed;
        } else {
            vx = 0.0;
            vz = 0.0;
        }

        if (jump && onGround) {
            vy = JUMP_VELOCITY;
            onGround = false;
            feedbackListener.accept(new Feedback(FeedbackKind.PLAYER_JUMP, 0, 0, 0, (short) 0));
        }
        vy += GRAVITY * step;

        moveAxisY(vy * step, chunkLookup);
        moveAxisX(vx * step, chunkLookup);
        moveAxisZ(vz * step, chunkLookup);
    }

    /** Amanatides & Woo 3D DDA raycast against solid, non-water voxel blocks. */
    public Optional<RaycastHit> raycastBlock(double maxReach, BiFunction<Integer, Integer, VoxelChunk> chunkLookup) {
        Objects.requireNonNull(chunkLookup, "chunkLookup");
        double ox = x;
        double oy = y + EYE_HEIGHT;
        double oz = z;

        double yawRad = Math.toRadians(yawDeg);
        double pitchRad = Math.toRadians(pitchDeg);
        double dx = -Math.sin(yawRad) * Math.cos(pitchRad);
        double dy = Math.sin(pitchRad);
        double dz = -Math.cos(yawRad) * Math.cos(pitchRad);

        int bx = (int) Math.floor(ox);
        int by = (int) Math.floor(oy);
        int bz = (int) Math.floor(oz);

        int stepX = dx > 0 ? 1 : -1;
        int stepY = dy > 0 ? 1 : -1;
        int stepZ = dz > 0 ? 1 : -1;

        double tDeltaX = dx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
        double tDeltaY = dy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dy);
        double tDeltaZ = dz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);

        double tMaxX = dx == 0 ? Double.POSITIVE_INFINITY
                : ((dx > 0 ? bx + 1 - ox : ox - bx) * tDeltaX);
        double tMaxY = dy == 0 ? Double.POSITIVE_INFINITY
                : ((dy > 0 ? by + 1 - oy : oy - by) * tDeltaY);
        double tMaxZ = dz == 0 ? Double.POSITIVE_INFINITY
                : ((dz > 0 ? bz + 1 - oz : oz - bz) * tDeltaZ);

        int lastNormalX = 0, lastNormalY = 0, lastNormalZ = 0;
        double dist = 0.0;

        while (dist <= maxReach) {
            short id = getWorldBlock(bx, by, bz, chunkLookup);
            if (id != VoxelChunkEngine.BLOCK_AIR && id != VoxelChunkEngine.BLOCK_LOCH_WATER) {
                return Optional.of(new RaycastHit(
                        bx, by, bz,
                        bx + lastNormalX, by + lastNormalY, bz + lastNormalZ,
                        id, dist
                ));
            }

            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                dist = tMaxX;
                bx += stepX;
                tMaxX += tDeltaX;
                lastNormalX = -stepX; lastNormalY = 0; lastNormalZ = 0;
            } else if (tMaxY < tMaxZ) {
                dist = tMaxY;
                by += stepY;
                tMaxY += tDeltaY;
                lastNormalX = 0; lastNormalY = -stepY; lastNormalZ = 0;
            } else {
                dist = tMaxZ;
                bz += stepZ;
                tMaxZ += tDeltaZ;
                lastNormalX = 0; lastNormalY = 0; lastNormalZ = -stepZ;
            }
        }
        return Optional.empty();
    }

    /** Left-click interaction: clears the targeted block and marks its chunk dirty. */
    public boolean breakTargetedBlock(double maxReach, BiFunction<Integer, Integer, VoxelChunk> chunkLookup) {
        Optional<RaycastHit> hit = raycastBlock(maxReach, chunkLookup);
        if (hit.isEmpty()) return false;
        RaycastHit h = hit.get();
        setWorldBlock(h.blockX(), h.blockY(), h.blockZ(), (short) VoxelChunkEngine.BLOCK_AIR, chunkLookup);
        feedbackListener.accept(new Feedback(
                FeedbackKind.BLOCK_BREAK, h.blockX(), h.blockY(), h.blockZ(), h.blockId()));
        return true;
    }

    /** Right-click interaction: places on the hit face, never inside the player hitbox. */
    public boolean placeSelectedBlock(double maxReach, BiFunction<Integer, Integer, VoxelChunk> chunkLookup) {
        Optional<RaycastHit> hit = raycastBlock(maxReach, chunkLookup);
        if (hit.isEmpty()) return false;
        RaycastHit h = hit.get();

        boolean overlapsPlayer =
                (h.placeX() + 1 > x - PLAYER_HALF_WIDTH && h.placeX() < x + PLAYER_HALF_WIDTH) &&
                (h.placeY() + 1 > y && h.placeY() < y + PLAYER_HEIGHT) &&
                (h.placeZ() + 1 > z - PLAYER_HALF_WIDTH && h.placeZ() < z + PLAYER_HALF_WIDTH);
        if (overlapsPlayer) return false;

        short block = (short) hotbar[selectedSlot];
        setWorldBlock(h.placeX(), h.placeY(), h.placeZ(), block, chunkLookup);
        feedbackListener.accept(new Feedback(
                FeedbackKind.BLOCK_PLACE, h.placeX(), h.placeY(), h.placeZ(), block));
        return true;
    }

    private void moveAxisY(double dy, BiFunction<Integer, Integer, VoxelChunk> chunkLookup) {
        double nextY = y + dy;
        if (collides(x, nextY, z, chunkLookup)) {
            if (dy < 0) {
                double landingY = Math.floor(nextY) + 1.0;
                if (landingY <= y) y = landingY;
                onGround = true;
            }
            vy = 0.0;
        } else {
            y = nextY;
            if (dy != 0) onGround = false;
        }
    }

    private void moveAxisX(double dx, BiFunction<Integer, Integer, VoxelChunk> chunkLookup) {
        double nextX = x + dx;
        if (!collides(nextX, y, z, chunkLookup)) x = nextX;
    }

    private void moveAxisZ(double dz, BiFunction<Integer, Integer, VoxelChunk> chunkLookup) {
        double nextZ = z + dz;
        if (!collides(x, y, nextZ, chunkLookup)) z = nextZ;
    }

    private boolean collides(double px, double py, double pz, BiFunction<Integer, Integer, VoxelChunk> chunkLookup) {
        int minX = (int) Math.floor(px - PLAYER_HALF_WIDTH);
        int maxX = (int) Math.floor(px + PLAYER_HALF_WIDTH);
        int minY = (int) Math.floor(py);
        int maxY = (int) Math.floor(py + PLAYER_HEIGHT);
        int minZ = (int) Math.floor(pz - PLAYER_HALF_WIDTH);
        int maxZ = (int) Math.floor(pz + PLAYER_HALF_WIDTH);

        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    short id = getWorldBlock(bx, by, bz, chunkLookup);
                    if (id != VoxelChunkEngine.BLOCK_AIR && id != VoxelChunkEngine.BLOCK_LOCH_WATER) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static short getWorldBlock(
            int wx, int wy, int wz, BiFunction<Integer, Integer, VoxelChunk> lookup) {
        if (wy < 0) return (short) VoxelChunkEngine.BLOCK_SLATE_STONE;
        if (wy >= VoxelChunkEngine.CHUNK_HEIGHT) return (short) VoxelChunkEngine.BLOCK_AIR;
        int cx = Math.floorDiv(wx, VoxelChunkEngine.CHUNK_WIDTH);
        int cz = Math.floorDiv(wz, VoxelChunkEngine.CHUNK_DEPTH);
        VoxelChunk chunk = lookup.apply(cx, cz);
        if (chunk == null) return (short) VoxelChunkEngine.BLOCK_AIR;
        return (short) chunk.getBlock(
                Math.floorMod(wx, VoxelChunkEngine.CHUNK_WIDTH),
                wy,
                Math.floorMod(wz, VoxelChunkEngine.CHUNK_DEPTH));
    }

    private static void setWorldBlock(
            int wx, int wy, int wz, short id, BiFunction<Integer, Integer, VoxelChunk> lookup) {
        if (wy < 0 || wy >= VoxelChunkEngine.CHUNK_HEIGHT) return;
        int cx = Math.floorDiv(wx, VoxelChunkEngine.CHUNK_WIDTH);
        int cz = Math.floorDiv(wz, VoxelChunkEngine.CHUNK_DEPTH);
        VoxelChunk chunk = lookup.apply(cx, cz);
        if (chunk != null) {
            chunk.setBlock(
                    Math.floorMod(wx, VoxelChunkEngine.CHUNK_WIDTH),
                    wy,
                    Math.floorMod(wz, VoxelChunkEngine.CHUNK_DEPTH),
                    id);
        }
    }

    public void look(float deltaYaw, float deltaPitch) {
        this.yawDeg = (this.yawDeg + deltaYaw) % 360.0f;
        this.pitchDeg = Math.clamp(this.pitchDeg + deltaPitch, -89.9f, 89.9f);
    }

    public void selectSlot(int slot) {
        this.selectedSlot = Math.clamp(slot, 0, hotbar.length - 1);
    }

    public void selectNextSlot(int delta) {
        int next = (selectedSlot + delta) % hotbar.length;
        selectSlot(next < 0 ? next + hotbar.length : next);
    }

    public short getSelectedBlock() { return (short) hotbar[selectedSlot]; }

    public String getSelectedBlockName() { return hotbarNames[selectedSlot]; }

    public int getSelectedSlot() { return selectedSlot; }

    /** The blocks in the hotbar, in order. */
    public int[] hotbarBlocks() { return hotbar.clone(); }

    /** The names shown for the hotbar's blocks, in order. */
    public java.util.List<String> hotbarNames() { return java.util.List.of(hotbarNames); }

    /** Moves the player, for (re)spawning. */
    public void teleport(double newX, double newY, double newZ) {
        x = newX;
        y = newY;
        z = newZ;
        vx = vy = vz = 0.0;
        onGround = false;
    }

    public double getX() { return x; }
    public double getY() { return y; }
    public double getZ() { return z; }
    public float getYawDeg() { return yawDeg; }
    public float getPitchDeg() { return pitchDeg; }
    public boolean isOnGround() { return onGround; }
}
