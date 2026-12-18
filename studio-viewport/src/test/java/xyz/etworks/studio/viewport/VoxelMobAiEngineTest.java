package xyz.etworks.studio.viewport;

import org.junit.jupiter.api.Test;
import xyz.etworks.studio.viewport.VoxelMobAiEngine.MobArchetype;
import xyz.etworks.studio.viewport.VoxelMobAiEngine.MobEntity;
import xyz.etworks.studio.viewport.VoxelMobAiEngine.ScheduleActivity;
import xyz.etworks.studio.viewport.VoxelMobAiEngine.VillagerProfession;

import static org.junit.jupiter.api.Assertions.*;

class VoxelMobAiEngineTest {

    @Test
    void villagerScheduleAndProfessionTradesAreDeterministic() {
        assertEquals(ScheduleActivity.SLEEP, VoxelMobAiEngine.resolveVillagerSchedule(22));
        assertEquals(ScheduleActivity.GATHER_AND_GOSSIP, VoxelMobAiEngine.resolveVillagerSchedule(7));
        assertEquals(ScheduleActivity.WORK_AT_POI, VoxelMobAiEngine.resolveVillagerSchedule(12));

        var engine = new VoxelMobAiEngine(7L);
        MobEntity villager = new MobEntity("v1", MobArchetype.VILLAGER, 3.5, 2.0, 4.5);
        villager.assignProfession(VillagerProfession.BLACKSMITH);
        engine.spawnMob(villager);

        assertEquals("Blacksmith", villager.profession.title);
        assertEquals(1, villager.trades.size());
        assertFalse(engine.executeTrade(villager, -1));
        assertTrue(engine.executeTrade(villager, 0));
        assertEquals(1, villager.trades.get(0).uses());
        assertEquals(10, villager.tradeXp);
        assertEquals(1, villager.tradeTier);
    }

    @Test
    void panicGoalOverridesWanderAndSeededMovementIsRepeatable() {
        var first = new VoxelMobAiEngine(11L);
        var second = new VoxelMobAiEngine(11L);
        MobEntity sheepA = new MobEntity("s", MobArchetype.WOOL_BAA, 4.5, 2.0, 4.5);
        MobEntity sheepB = new MobEntity("s", MobArchetype.WOOL_BAA, 4.5, 2.0, 4.5);
        first.spawnMob(sheepA);
        second.spawnMob(sheepB);
        first.triggerPanic(sheepA, 20);
        second.triggerPanic(sheepB, 20);

        var lookup = new VoxelChunkEngine.VoxelChunk(
                new VoxelChunkEngine.ChunkData(0, 0, new int[VoxelChunkEngine.VOLUME]));

        first.tickAll(1.0 / 60.0, 12, 4.5, 2.0, 4.5, false,
                (cx, cz) -> cx == 0 && cz == 0 ? lookup : null);
        second.tickAll(1.0 / 60.0, 12, 4.5, 2.0, 4.5, false,
                (cx, cz) -> cx == 0 && cz == 0 ? lookup : null);

        assertEquals("PanicFleeGoal", sheepA.activeGoalName);
        assertEquals(sheepB.x, sheepA.x);
        assertEquals(sheepB.z, sheepA.z);
    }
}
