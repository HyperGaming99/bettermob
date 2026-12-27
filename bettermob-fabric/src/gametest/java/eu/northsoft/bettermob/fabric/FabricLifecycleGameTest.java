package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.PlatformEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerLoadedC2SPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

import java.util.function.Consumer;

public final class FabricLifecycleGameTest {
    private static final int MAX_TICKS = 1_000_000;

    @GameTest(maxTicks = MAX_TICKS)
    public void deadMobLeavesNoState(TestContext context) {
        play(context, LifecycleScenario::deadMobLeavesNoState);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void chunkReloadRegistersMobOnce(TestContext context) {
        play(context, LifecycleScenario::chunkReloadRegistersMobOnce);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void dimensionChangeKeepsMobAndState(TestContext context) {
        play(context, LifecycleScenario::dimensionChangeKeepsMobAndState);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void hitTriggersMatchPaper(TestContext context) {
        play(context, LifecycleScenario::hitTriggersMatchPaper);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void tasksFollowTheMobAndTheServerThread(TestContext context) {
        play(context, LifecycleScenario::tasksFollowTheMobAndTheServerThread);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void modelsAreOptionalAndNeverPileUp(TestContext context) {
        play(context, LifecycleScenario::modelsAreOptionalAndNeverPileUp);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void modelsAreOptionalAndSurviveReloads(TestContext context) {
        play(context, LifecycleScenario::modelsAreOptionalAndSurviveReloads);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void rightClickRunsInteractOnce(TestContext context) {
        play(context, LifecycleScenario::rightClickRunsInteractOnce);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void longRunLeavesNothingBehind(TestContext context) {
        play(context, LifecycleScenario::longRunLeavesNothingBehind);
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void spawnerKeepsItsLimit(TestContext context) {
        play(context, LifecycleScenario::spawnerKeepsItsLimit);
    }

    private static void play(TestContext context, Consumer<LifecycleScenario> script) {
        script.accept(new LifecycleScenario(new Server(context)));
    }

    private record Server(TestContext context) implements LifecycleScenario.GameServer {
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
