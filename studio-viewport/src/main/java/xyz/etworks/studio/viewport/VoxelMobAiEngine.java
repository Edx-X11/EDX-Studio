package xyz.etworks.studio.viewport;

import xyz.etworks.studio.viewport.VoxelChunkEngine.VoxelChunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.BiFunction;

/**
 * Deterministic mob goal-selector prototype for Marshintine playtests. Uses only voxel
 * lookups and fixed seeds; no renderer, GPU context, network, or external binary is needed.
 */
public final class VoxelMobAiEngine {

    public enum MobArchetype {
        WOOL_BAA, ROSE_FOX, VILLAGER, IRON_WARDEN
    }

    public enum VillagerProfession {
        NONE("Nitwit", "none"),
        GLASSMAKER("Glassmaker", "marshintine:rose_kiln"),
        BLACKSMITH("Blacksmith", "marshintine:village_anvil"),
        HERBALIST("Herbalist", "marshintine:apothecary_table"),
        SHEPHERD("Shepherd", "marshintine:wool_loom");

        public final String title;
        public final String poiBlockId;

        VillagerProfession(String title, String poiBlockId) {
            this.title = title;
            this.poiBlockId = poiBlockId;
        }
    }

    public enum ScheduleActivity { SLEEP, GATHER_AND_GOSSIP, WORK_AT_POI, IDLE_WANDER }

    public record TradeOffer(
            String inputItemId, int inputCount,
            String outputItemId, int outputCount,
            int maxUses, int uses, int xpReward
    ) {}

    public static final class MobEntity {
        public final String id;
        public final MobArchetype archetype;
        public double x, y, z;
        public double vx, vy, vz;
        public float yawDeg;
        public boolean onGround;

        public VillagerProfession profession = VillagerProfession.NONE;
        public int tradeTier = 1;
        public int tradeXp = 0;
        public int[] claimedBedPos;
        public int[] claimedJobPoiPos;
        public int panicTicksRemaining = 0;
        public int wanderCooldownTicks = 0;
        public double targetX, targetY, targetZ;
        public boolean hasMoveTarget = false;
        public String activeGoalName = "Idle";
        public final List<TradeOffer> trades = new ArrayList<>();

        public MobEntity(String id, MobArchetype archetype, double x, double y, double z) {
            this.id = Objects.requireNonNull(id, "id");
            this.archetype = Objects.requireNonNull(archetype, "archetype");
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public void assignProfession(VillagerProfession profession) {
            this.profession = Objects.requireNonNull(profession, "profession");
            trades.clear();
            switch (profession) {
                case GLASSMAKER -> {
                    trades.add(new TradeOffer("marshintine:rose_crystal", 4, "marshintine:rose_crystal_lantern", 2, 12, 0, 5));
                    trades.add(new TradeOffer("marshintine:slate_stone", 16, "marshintine:stained_rose_glass", 8, 16, 0, 5));
                }
                case BLACKSMITH -> trades.add(new TradeOffer("marshintine:slate_stone", 12, "rbi:iron_blade", 1, 8, 0, 10));
                case HERBALIST -> trades.add(new TradeOffer("marshintine:rose_grass", 8, "marshintine:valley_tea", 2, 16, 0, 4));
                case SHEPHERD -> trades.add(new TradeOffer("marshintine:wool", 6, "marshintine:wool_loom", 1, 12, 0, 5));
                case NONE -> { }
            }
        }
    }

    private final List<MobEntity> mobs = new ArrayList<>();
    private final Random random;

    public VoxelMobAiEngine(long seed) {
        this.random = new Random(seed);
    }

    public void spawnMob(MobEntity mob) {
        mobs.add(Objects.requireNonNull(mob, "mob"));
    }

    public List<MobEntity> getMobs() {
        return Collections.unmodifiableList(mobs);
    }

    public static ScheduleActivity resolveVillagerSchedule(double hourOfDay) {
        double hour = ((hourOfDay % 24.0) + 24.0) % 24.0;
        if (hour >= 20.0 || hour < 6.0) return ScheduleActivity.SLEEP;
        if (hour < 8.0 || (hour >= 17.0 && hour < 20.0)) return ScheduleActivity.GATHER_AND_GOSSIP;
        if (hour >= 8.0 && hour < 17.0) return ScheduleActivity.WORK_AT_POI;
        return ScheduleActivity.IDLE_WANDER;
    }

    public void tickAll(
            double dt,
            double hourOfDay,
            double playerX, double playerY, double playerZ,
            boolean playerHoldingTemptItem,
            BiFunction<Integer, Integer, VoxelChunk> chunkLookup
    ) {
        Objects.requireNonNull(chunkLookup, "chunkLookup");
        double step = Math.max(0.0, Math.min(dt, 0.10));
        for (MobEntity mob : mobs) {
            selectGoal(mob, hourOfDay, playerX, playerY, playerZ, playerHoldingTemptItem);
            stepPhysics(mob, step, chunkLookup);
        }
    }

    private void selectGoal(
            MobEntity mob, double hourOfDay,
            double playerX, double playerY, double playerZ,
            boolean playerHoldingTemptItem
    ) {
        if (mob.panicTicksRemaining > 0) {
            mob.panicTicksRemaining--;
            mob.activeGoalName = "PanicFleeGoal";
            if (!mob.hasMoveTarget) pickRandomNearbyTarget(mob, 8.0);
            return;
        }

        if (mob.archetype == MobArchetype.VILLAGER) {
            ScheduleActivity activity = resolveVillagerSchedule(hourOfDay);
            if (activity == ScheduleActivity.SLEEP && mob.claimedBedPos != null) {
                mob.activeGoalName = "SleepInBedGoal";
                setTarget(mob, mob.claimedBedPos[0] + 0.5, mob.claimedBedPos[1], mob.claimedBedPos[2] + 0.5);
                return;
            }
            if (activity == ScheduleActivity.WORK_AT_POI && mob.claimedJobPoiPos != null) {
                mob.activeGoalName = "WorkAtPoiGoal(" + mob.profession.title + ")";
                setTarget(mob, mob.claimedJobPoiPos[0] + 0.5, mob.claimedJobPoiPos[1], mob.claimedJobPoiPos[2] + 0.5);
                return;
            }
            if (activity == ScheduleActivity.GATHER_AND_GOSSIP) {
                mob.activeGoalName = "GatherAndGossipGoal";
            }
        }

        double distanceSq = distanceSq(mob.x, mob.y, mob.z, playerX, playerY, playerZ);
        if (playerHoldingTemptItem
                && (mob.archetype == MobArchetype.WOOL_BAA || mob.archetype == MobArchetype.ROSE_FOX)
                && distanceSq <= 64.0) {
            mob.activeGoalName = "TemptFollowGoal";
            if (distanceSq > 4.0) setTarget(mob, playerX, playerY, playerZ);
            else mob.hasMoveTarget = false;
            return;
        }

        if (distanceSq <= 36.0 && !mob.hasMoveTarget) {
            mob.activeGoalName = "LookAtPlayerGoal";
            mob.yawDeg = (float) Math.toDegrees(Math.atan2(-(playerX - mob.x), -(playerZ - mob.z)));
            return;
        }

        mob.activeGoalName = "RandomStrollGoal";
        if (!mob.hasMoveTarget) {
            if (mob.wanderCooldownTicks > 0) {
                mob.wanderCooldownTicks--;
            } else {
                pickRandomNearbyTarget(mob, 6.0);
                mob.wanderCooldownTicks = 40 + random.nextInt(80);
            }
        }
    }

    private void stepPhysics(MobEntity mob, double dt, BiFunction<Integer, Integer, VoxelChunk> chunkLookup) {
        double moveSpeed = mob.panicTicksRemaining > 0 ? 4.4 : 2.1;
        if (mob.hasMoveTarget) {
            double dx = mob.targetX - mob.x;
            double dz = mob.targetZ - mob.z;
            double horizontal = Math.hypot(dx, dz);
            if (horizontal < 0.45) {
                mob.hasMoveTarget = false;
                mob.vx = 0.0;
                mob.vz = 0.0;
            } else {
                mob.vx = (dx / horizontal) * moveSpeed;
                mob.vz = (dz / horizontal) * moveSpeed;
                mob.yawDeg = (float) Math.toDegrees(Math.atan2(-dx, -dz));
            }
        } else {
            mob.vx = 0.0;
            mob.vz = 0.0;
        }

        short feetBlock = (short) getBlockAt(mob.x, mob.y + 0.2, mob.z, chunkLookup);
        if (feetBlock == VoxelChunkEngine.BLOCK_WATER) {
            mob.vy = 3.2;
        } else {
            mob.vy += -28.0 * dt;
        }

        double nextY = mob.y + mob.vy * dt;
        if (isSolid(mob.x, nextY, mob.z, chunkLookup)) {
            if (mob.vy < 0) mob.onGround = true;
            mob.vy = 0.0;
        } else {
            mob.y = nextY;
            mob.onGround = false;
        }

        double nextX = mob.x + mob.vx * dt;
        double nextZ = mob.z + mob.vz * dt;
        if (!isSolid(nextX, mob.y + 0.1, nextZ, chunkLookup)) {
            mob.x = nextX;
            mob.z = nextZ;
        } else if (mob.onGround
                && !isSolid(nextX, mob.y + 1.1, nextZ, chunkLookup)
                && !isSolid(nextX, mob.y + 2.1, nextZ, chunkLookup)) {
            mob.vy = 8.4;
            mob.onGround = false;
        } else {
            mob.hasMoveTarget = false;
        }
    }

    public void triggerPanic(MobEntity mob, int ticks) {
        Objects.requireNonNull(mob, "mob");
        mob.panicTicksRemaining = Math.max(mob.panicTicksRemaining, ticks);
        mob.hasMoveTarget = false;
    }

    public boolean executeTrade(MobEntity villager, int tradeIndex) {
        if (villager == null || villager.archetype != MobArchetype.VILLAGER
                || tradeIndex < 0 || tradeIndex >= villager.trades.size()) return false;
        TradeOffer offer = villager.trades.get(tradeIndex);
        if (offer.uses() >= offer.maxUses()) return false;
        villager.trades.set(tradeIndex, new TradeOffer(
                offer.inputItemId(), offer.inputCount(),
                offer.outputItemId(), offer.outputCount(),
                offer.maxUses(), offer.uses() + 1, offer.xpReward()));
        villager.tradeXp += offer.xpReward();
        villager.tradeTier = Math.min(5, 1 + villager.tradeXp / 25);
        return true;
    }

    private void pickRandomNearbyTarget(MobEntity mob, double radius) {
        double angle = random.nextDouble() * Math.PI * 2.0;
        double distance = 2.0 + random.nextDouble() * radius;
        setTarget(mob, mob.x + Math.cos(angle) * distance, mob.y, mob.z + Math.sin(angle) * distance);
    }

    private static void setTarget(MobEntity mob, double tx, double ty, double tz) {
        mob.targetX = tx;
        mob.targetY = ty;
        mob.targetZ = tz;
        mob.hasMoveTarget = true;
    }

    private static boolean isSolid(double wx, double wy, double wz, BiFunction<Integer, Integer, VoxelChunk> lookup) {
        int id = getBlockAt(wx, wy, wz, lookup);
        return id != VoxelChunkEngine.BLOCK_AIR && id != VoxelChunkEngine.BLOCK_WATER;
    }

    private static int getBlockAt(double wx, double wy, double wz, BiFunction<Integer, Integer, VoxelChunk> lookup) {
        int bx = (int) Math.floor(wx);
        int by = (int) Math.floor(wy);
        int bz = (int) Math.floor(wz);
        if (by < 0) return VoxelChunkEngine.BLOCK_BEDROCK;
        if (by >= VoxelChunkEngine.CHUNK_HEIGHT) return VoxelChunkEngine.BLOCK_AIR;
        VoxelChunk chunk = lookup.apply(
                Math.floorDiv(bx, VoxelChunkEngine.CHUNK_WIDTH),
                Math.floorDiv(bz, VoxelChunkEngine.CHUNK_DEPTH));
        if (chunk == null) return VoxelChunkEngine.BLOCK_AIR;
        return chunk.getBlock(
                Math.floorMod(bx, VoxelChunkEngine.CHUNK_WIDTH),
                by,
                Math.floorMod(bz, VoxelChunkEngine.CHUNK_DEPTH));
    }

    private static double distanceSq(double x1, double y1, double z1, double x2, double y2, double z2) {
        double dx = x1 - x2, dy = y1 - y2, dz = z1 - z2;
        return dx * dx + dy * dy + dz * dz;
    }
}
