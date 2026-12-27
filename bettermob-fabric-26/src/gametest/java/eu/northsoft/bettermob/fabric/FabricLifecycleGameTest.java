package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.PlatformEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

public final class FabricLifecycleGameTest {
    private static final int MAX_TICKS = 1_000_000;

    @GameTest(maxTicks = MAX_TICKS)
    public void deadMobLeavesNoState(GameTestHelper context) {
        play(context, LifecycleScenario::deadMobLeavesNoState);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void chunkReloadRegistersMobOnce(GameTestHelper context) {
        play(context, LifecycleScenario::chunkReloadRegistersMobOnce);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void dimensionChangeKeepsMobAndState(GameTestHelper context) {
        play(context, LifecycleScenario::dimensionChangeKeepsMobAndState);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void hitTriggersMatchPaper(GameTestHelper context) {
        play(context, LifecycleScenario::hitTriggersMatchPaper);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void tasksFollowTheMobAndTheServerThread(GameTestHelper context) {
        play(context, LifecycleScenario::tasksFollowTheMobAndTheServerThread);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void modelsAreOptionalAndNeverPileUp(GameTestHelper context) {
        play(context, LifecycleScenario::modelsAreOptionalAndNeverPileUp);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void modelsAreOptionalAndSurviveReloads(GameTestHelper context) {
        play(context, LifecycleScenario::modelsAreOptionalAndSurviveReloads);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void rightClickRunsInteractOnce(GameTestHelper context) {
        play(context, LifecycleScenario::rightClickRunsInteractOnce);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void longRunLeavesNothingBehind(GameTestHelper context) {
        play(context, LifecycleScenario::longRunLeavesNothingBehind);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void spawnerKeepsItsLimit(GameTestHelper context) {
        play(context, LifecycleScenario::spawnerKeepsItsLimit);
    }

    private static void play(GameTestHelper context, Consumer<LifecycleScenario> script) {
        script.accept(new LifecycleScenario(new Server(context)));
    }

    private record Server(GameTestHelper context) implements LifecycleScenario.GameServer {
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
