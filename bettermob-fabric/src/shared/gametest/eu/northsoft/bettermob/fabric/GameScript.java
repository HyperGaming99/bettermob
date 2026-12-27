package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.mob.MobDefinition;
import eu.northsoft.bettermob.mob.MobDefinitionParser;
import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.PlatformWorld;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.platform.YamlConfig;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

abstract class GameScript {
    static final String WORLD = "minecraft:overworld";
    static final String NETHER = "minecraft:the_nether";
    static final int GROUND = 100;
    private static final List<GameScript> RUNNING = new CopyOnWriteArrayList<>();
    private static final long SETTLE_NANOS = 3_000_000_000L;
    private static final long STEP_NANOS = 60_000_000_000L;

    static {
        ServerTickEvents.END_SERVER_TICK.register(server ->
                RUNNING.forEach(script -> script.server.onNextTick(script::tick)));
    }

    private record Step(String name, BooleanSupplier ready, Runnable action) {}

    final GameServer server;
    final BetterMobFabricMod mod = BetterMobFabricMod.instance();
    private final Deque<Step> steps = new ArrayDeque<>();
    private long deadline;

    GameScript(GameServer server) {
        this.server = server;
        RUNNING.add(this);
    }

    void keepWaiting() {
        deadline = 0;
    }

    private void tick() {
        boolean passed = false;
        try {
            advance();
            passed = true;
        } finally {
            if (!passed || steps.isEmpty()) RUNNING.remove(this);
        }
    }

    private void advance() {
        Step step = steps.peek();
        if (!step.ready().getAsBoolean()) {
            if (deadline == 0) deadline = System.nanoTime() + STEP_NANOS;
            server.check(System.nanoTime() < deadline, "Timed out waiting until " + step.name());
            return;
        }
        deadline = 0;
        steps.remove();
        step.action().run();
        if (steps.isEmpty()) server.succeed();
    }

    void settle() {
        long[] end = new long[1];
        when("everything settled", () -> {
            if (end[0] == 0) end[0] = System.nanoTime() + SETTLE_NANOS;
            return System.nanoTime() > end[0];
        }, () -> { });
    }

    void buildPen(Position spot) {
        int west = chunk(spot.x()) * 16;
        int north = chunk(spot.z()) * 16;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                boolean edge = x == 0 || x == 15 || z == 0 || z == 15;
                world().setBlock(west + x, GROUND - 1, north + z, "minecraft:stone");
                for (int y = 0; y < 3; y++) {
                    world().setBlock(west + x, GROUND + y, north + z, edge ? "minecraft:glass" : "minecraft:air");
                }
            }
        }
    }

    void force(Position spot, boolean forced) {
        server.forceChunk(chunk(spot.x()), chunk(spot.z()), forced);
    }

    void when(String name, BooleanSupplier ready, Runnable action) {
        steps.add(new Step(name, ready, action));
    }

    void run(Runnable action) {
        when("now", () -> true, action);
    }

    void pause(int ticks) {
        int[] left = {ticks};
        when("the pause is over", () -> left[0]-- <= 0, () -> { });
    }

    PlatformLivingEntity spawn(String mobId, Position spot) {
        MobDefinition definition = mod.mobRegistry().get(mobId);
        PlatformLivingEntity living = (PlatformLivingEntity) world().spawn(definition.type, spot).orElseThrow();
        mod.mobManager().register(living.uuid(), definition, living);
        return living;
    }

    boolean loaded(Position spot) {
        return FabricAdapters.entitiesLoaded(world(), spot.x(), spot.z(), 0);
    }

    PlatformWorld world() {
        return world(WORLD);
    }

    PlatformWorld world(String key) {
        return mod.platform().world(key).orElseThrow();
    }

    static MobDefinition mob(String id, String yaml) {
        return MobDefinitionParser.parse(id, YamlConfig.load(yaml), warning -> {
            throw new IllegalStateException(warning);
        });
    }

    static Position chunkCenter(int chunk) {
        return new Position(WORLD, chunk * 16 + 8, GROUND, 8, 0, 0);
    }

    static int chunk(double coordinate) {
        return (int) Math.floor(coordinate) >> 4;
    }

    interface GameServer {
        void onNextTick(Runnable action);

        void forceChunk(int chunkX, int chunkZ, boolean forced);

        PlatformEntity joinPlayer();

        void rightClick(PlatformEntity player, PlatformEntity target);

        void setGamemaster(PlatformEntity player, boolean gamemaster);

        String sentCommandTree(PlatformEntity player);

        void askForSuggestions(PlatformEntity player, String command);

        Collection<String> sentSuggestions(PlatformEntity player);

        void check(boolean condition, String message);

        void succeed();
    }
}
