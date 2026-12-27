package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.PlatformEntity;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.test.TestContext;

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
    public void spawnerKeepsItsLimit(TestContext context) {
        play(context, LifecycleScenario::spawnerKeepsItsLimit);
    }

    private static void play(TestContext context, Consumer<LifecycleScenario> script) {
        LifecycleScenario scenario = new LifecycleScenario(new Server(context));
        script.accept(scenario);
        context.runAtEveryTick(scenario::tick);
    }

    private record Server(TestContext context) implements LifecycleScenario.GameServer {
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
        public void check(boolean condition, String message) {
            context.assertTrue(condition, message);
        }

        @Override
        public void succeed() {
            context.complete();
        }
    }
}
