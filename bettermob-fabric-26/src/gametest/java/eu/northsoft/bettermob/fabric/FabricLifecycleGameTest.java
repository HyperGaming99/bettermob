package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.PlatformEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

public final class FabricLifecycleGameTest {
    private static final int MAX_TICKS = 1_000_000;

    @GameTest(maxTicks = MAX_TICKS)
    public void deadMobLeavesNoState(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).deadMobLeavesNoState();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void chunkReloadRegistersMobOnce(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).chunkReloadRegistersMobOnce();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void dimensionChangeKeepsMobAndState(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).dimensionChangeKeepsMobAndState();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void hitTriggersMatchPaper(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).hitTriggersMatchPaper();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void tasksFollowTheMobAndTheServerThread(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).tasksFollowTheMobAndTheServerThread();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void modelsAreOptionalAndNeverPileUp(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).modelsAreOptionalAndNeverPileUp();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void modelsAreOptionalAndSurviveReloads(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).modelsAreOptionalAndSurviveReloads();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void rightClickRunsInteractOnce(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).rightClickRunsInteractOnce();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void longRunLeavesNothingBehind(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).longRunLeavesNothingBehind();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void spawnerKeepsItsLimit(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).spawnerKeepsItsLimit();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void reloadsLeaveNothingBehind(GameTestHelper context) {
        new PerformanceScenario(new Server(context)).reloadsLeaveNothingBehind();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void idleMobsCreateAlmostNoGarbage(GameTestHelper context) {
        new PerformanceScenario(new Server(context)).idleMobsCreateAlmostNoGarbage();
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void measureBaseline(GameTestHelper context) {
        new PerformanceScenario(new Server(context)).measureBaseline();
    }

    private record Server(GameTestHelper context) implements GameScript.GameServer {
        @Override
        public void onNextTick(Runnable action) {
            context.runAfterDelay(1, action);
        }

        @Override
        public void forceChunk(int chunkX, int chunkZ, boolean forced) {
            context.getLevel().setChunkForced(chunkX, chunkZ, forced);
        }

        @Override
        @SuppressWarnings("removal")
        public PlatformEntity joinPlayer() {
            return FabricAdapters.entity(context.makeMockServerPlayerInLevel());
        }

        @Override
        public void rightClick(PlatformEntity player, PlatformEntity target) {
            var connection = ((ServerPlayer) player.handle()).connection;
            connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
            connection.handleInteract(new ServerboundInteractPacket(FabricAdapters.minecraft(target).getId(), InteractionHand.MAIN_HAND, Vec3.ZERO, false));
        }

        @Override
        public void check(boolean condition, String message) {
            context.assertTrue(condition, message);
        }

        @Override
        public void succeed() {
            context.succeed();
        }
    }
}
