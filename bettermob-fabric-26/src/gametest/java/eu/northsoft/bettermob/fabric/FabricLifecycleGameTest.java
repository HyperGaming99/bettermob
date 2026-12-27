package eu.northsoft.bettermob.fabric;

import com.mojang.brigadier.suggestion.Suggestion;
import eu.northsoft.bettermob.platform.PlatformEntity;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Optional;
import java.util.stream.Stream;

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
    public void commandsReachPlayersAndSpawnMobs(GameTestHelper context) {
        new LifecycleScenario(new Server(context)).commandsReachPlayersAndSpawnMobs();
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
        public void setGamemaster(PlatformEntity player, boolean gamemaster) {
            var players = context.getLevel().getServer().getPlayerList();
            var profile = ((ServerPlayer) player.handle()).nameAndId();
            if (gamemaster) players.op(profile, Optional.of(LevelBasedPermissionSet.GAMEMASTER), Optional.empty());
            else players.deop(profile);
        }

        @Override
        @SuppressWarnings("unchecked")
        public String sentCommandTree(PlatformEntity player) {
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), context.getLevel().registryAccess());
            var codec = (StreamCodec<Object, ClientboundCommandsPacket>) (Object) ClientboundCommandsPacket.STREAM_CODEC;
            codec.encode(buffer, sent(player, ClientboundCommandsPacket.class).reduce((first, last) -> last).orElseThrow());
            String content = buffer.toString(StandardCharsets.UTF_8);
            codec.decode(buffer);
            check(!buffer.isReadable(), "The command tree was not read completely");
            return content;
        }

        @Override
        public void askForSuggestions(PlatformEntity player, String command) {
            var connection = ((ServerPlayer) player.handle()).connection;
            connection.handleCustomCommandSuggestions(new ServerboundCommandSuggestionPacket(1, command));
            connection.tick();
        }

        @Override
        public Collection<String> sentSuggestions(PlatformEntity player) {
            return sent(player, ClientboundCommandSuggestionsPacket.class)
                    .flatMap(packet -> packet.toSuggestions().getList().stream()).map(Suggestion::getText).toList();
        }

        private static <T> Stream<T> sent(PlatformEntity player, Class<T> type) {
            var connection = field(ServerCommonPacketListenerImpl.class, "connection", ((ServerPlayer) player.handle()).connection);
            var channel = (EmbeddedChannel) field(Connection.class, "channel", connection);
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
            context.succeed();
        }
    }
}
