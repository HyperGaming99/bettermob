package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.PlatformEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerLoadedC2SPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

public final class FabricLifecycleGameTest {
    private static final int MAX_TICKS = 1_000_000;

    @GameTest(maxTicks = MAX_TICKS)
    public void deadMobLeavesNoState(TestContext context) {
        new LifecycleScenario(new Server(context)).deadMobLeavesNoState();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void chunkReloadRegistersMobOnce(TestContext context) {
        new LifecycleScenario(new Server(context)).chunkReloadRegistersMobOnce();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void dimensionChangeKeepsMobAndState(TestContext context) {
        new LifecycleScenario(new Server(context)).dimensionChangeKeepsMobAndState();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void hitTriggersMatchPaper(TestContext context) {
        new LifecycleScenario(new Server(context)).hitTriggersMatchPaper();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void tasksFollowTheMobAndTheServerThread(TestContext context) {
        new LifecycleScenario(new Server(context)).tasksFollowTheMobAndTheServerThread();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void modelsAreOptionalAndNeverPileUp(TestContext context) {
        new LifecycleScenario(new Server(context)).modelsAreOptionalAndNeverPileUp();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void modelsAreOptionalAndSurviveReloads(TestContext context) {
        new LifecycleScenario(new Server(context)).modelsAreOptionalAndSurviveReloads();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void rightClickRunsInteractOnce(TestContext context) {
        new LifecycleScenario(new Server(context)).rightClickRunsInteractOnce();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void longRunLeavesNothingBehind(TestContext context) {
        new LifecycleScenario(new Server(context)).longRunLeavesNothingBehind();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void spawnerKeepsItsLimit(TestContext context) {
        new LifecycleScenario(new Server(context)).spawnerKeepsItsLimit();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void reloadsLeaveNothingBehind(TestContext context) {
        new PerformanceScenario(new Server(context)).reloadsLeaveNothingBehind();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void idleMobsCreateAlmostNoGarbage(TestContext context) {
        new PerformanceScenario(new Server(context)).idleMobsCreateAlmostNoGarbage();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void measureBaseline(TestContext context) {
        new PerformanceScenario(new Server(context)).measureBaseline();
    }

    private record Server(TestContext context) implements GameScript.GameServer {
        @Override
        public void onNextTick(Runnable action) {
            context.waitAndRun(1, action);
        }

        @Override
        public void forceChunk(int chunkX, int chunkZ, boolean forced) {
            context.getWorld().setChunkForced(chunkX, chunkZ, forced);
        }

        @Override
        @SuppressWarnings("removal")
        public PlatformEntity joinPlayer() {
            return FabricAdapters.entity(context.createMockCreativeServerPlayerInWorld());
        }

        @Override
        public void rightClick(PlatformEntity player, PlatformEntity target) {
            var handler = ((ServerPlayerEntity) player.handle()).networkHandler;
            var entity = FabricAdapters.minecraft(target);
            handler.onPlayerLoaded(new PlayerLoadedC2SPacket());
            handler.onPlayerInteractEntity(PlayerInteractEntityC2SPacket.interactAt(entity, false, Hand.MAIN_HAND, Vec3d.ZERO));
            handler.onPlayerInteractEntity(PlayerInteractEntityC2SPacket.interact(entity, false, Hand.MAIN_HAND));
        }

        @Override
        public void check(boolean condition, String message) {
            context.assertTrue(condition, message);
        }

        @Override
        public void succeed() {
            context.complete();
        }
    }
}
