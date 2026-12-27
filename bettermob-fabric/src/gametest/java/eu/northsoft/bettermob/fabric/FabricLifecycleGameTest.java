package eu.northsoft.bettermob.fabric;

import com.mojang.brigadier.suggestion.Suggestion;
import eu.northsoft.bettermob.platform.PlatformEntity;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.command.permission.LeveledPermissionPredicate;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerLoadedC2SPacket;
import net.minecraft.network.packet.c2s.play.RequestCommandCompletionsC2SPacket;
import net.minecraft.network.packet.s2c.play.CommandSuggestionsS2CPacket;
import net.minecraft.network.packet.s2c.play.CommandTreeS2CPacket;
import net.minecraft.server.network.ServerCommonNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Optional;
import java.util.stream.Stream;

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
    public void commandsReachPlayersAndSpawnMobs(TestContext context) {
        new LifecycleScenario(new Server(context)).commandsReachPlayersAndSpawnMobs();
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
        public void setGamemaster(PlatformEntity player, boolean gamemaster) {
            var players = context.getWorld().getServer().getPlayerManager();
            var profile = ((ServerPlayerEntity) player.handle()).getPlayerConfigEntry();
            if (gamemaster) players.addToOperators(profile, Optional.of(LeveledPermissionPredicate.GAMEMASTERS), Optional.empty());
            else players.removeFromOperators(profile);
        }

        @Override
        public String sentCommandTree(PlatformEntity player) {
            var buffer = new RegistryByteBuf(Unpooled.buffer(), context.getWorld().getRegistryManager());
            CommandTreeS2CPacket.CODEC.encode(buffer, sent(player, CommandTreeS2CPacket.class).reduce((first, last) -> last).orElseThrow());
            String content = buffer.toString(StandardCharsets.UTF_8);
            CommandTreeS2CPacket.CODEC.decode(buffer);
            check(!buffer.isReadable(), "The command tree was not read completely");
            return content;
        }

        @Override
        public void askForSuggestions(PlatformEntity player, String command) {
            ((ServerPlayerEntity) player.handle()).networkHandler.onRequestCommandCompletions(new RequestCommandCompletionsC2SPacket(1, command));
        }

        @Override
        public Collection<String> sentSuggestions(PlatformEntity player) {
            return sent(player, CommandSuggestionsS2CPacket.class)
                    .flatMap(packet -> packet.getSuggestions().getList().stream()).map(Suggestion::getText).toList();
        }

        private static <T> Stream<T> sent(PlatformEntity player, Class<T> type) {
            var connection = field(ServerCommonNetworkHandler.class, "connection", ((ServerPlayerEntity) player.handle()).networkHandler);
            var channel = (EmbeddedChannel) field(ClientConnection.class, "channel", connection);
            return channel.outboundMessages().stream().filter(type::isInstance).map(type::cast);
        }

        private static Object field(Class<?> type, String name, Object owner) {
            try {
                var field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(owner);
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException(exception);
            }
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
