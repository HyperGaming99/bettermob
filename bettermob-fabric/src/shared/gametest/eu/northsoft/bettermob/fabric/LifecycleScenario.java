package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.mob.MobDefinition;
import eu.northsoft.bettermob.mob.MobDefinitionParser;
import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.PlatformWorld;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.platform.YamlConfig;
import eu.northsoft.bettermob.skill.SkillStep;
import eu.northsoft.bettermob.skill.core.CoreSkillContext;
import eu.northsoft.bettermob.spawner.SpawnerDefinition;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

final class LifecycleScenario {
    private static final String WORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final int GROUND = 100;
    private static final long STEP_NANOS = 60_000_000_000L;
    private static final Map<UUID, Integer> LOADS = new ConcurrentHashMap<>();
    private static final List<String> HITS = new CopyOnWriteArrayList<>();

    private record Step(String name, BooleanSupplier ready, Runnable action) {}

    private final GameServer server;
    private final BetterMobFabricMod mod = BetterMobFabricMod.instance();
    private final Deque<Step> steps = new ArrayDeque<>();
    private long deadline;
    private PlatformLivingEntity mob;
    private PlatformEntity player;

    LifecycleScenario(GameServer server) {
        this.server = server;
        mod.skillEngine().registerMechanic("gt_loaded", (context, target, params) ->
                LOADS.merge(context.caster().uuid(), 1, Integer::sum));
        mod.skillEngine().registerMechanic("gt_hit", (context, target, params) ->
                HITS.add(params.get("e") + (context.trigger() == null ? "" : " by other")));
        Map<String, MobDefinition> mobs = new LinkedHashMap<>();
        mobs.put("gt_fighter", mob("gt_fighter", "Type: COW\nSkills:\n  - gt_hit{e=attack} ~onAttack\n"));
        mobs.put("gt_victim", mob("gt_victim", "Type: COW\nHealth: 100\nSkills:\n  - gt_hit{e=damaged} ~onDamaged\n  - heal{a=5} @self ~onDamaged\n  - gt_hit{e=death} ~onDeath\n  - heal{a=5} @self ~onDeath\n"));
        mobs.put("gt_cow", mob("gt_cow", "Type: COW\nSkills:\n  - gt_loaded @self ~onLoad\n"));
        mobs.put("gt_ghost", mob("gt_ghost", "Type: COW\nSkills:\n  - remove @self ~onSpawn\n"));
        mod.mobRegistry().apply(new FabricDefinitions<>(mobs, Map.of()));
    }

    void tick() {
        if (steps.isEmpty()) return;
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

    void deadMobLeavesNoState() {
        Position spot = chunkCenter(2000);
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            mob = spawn("gt_cow", spot);
            mod.skillEngine().state().setGcd(mob.uuid(), 72_000);
            server.check(mod.mobManager().get(mob.uuid()) != null, "The spawned mob is not registered");
            mob.damage(10_000, null);
            server.check(mod.mobManager().get(mob.uuid()) == null, "The dead mob is still registered");
        });
        when("the corpse is gone", () -> world().entity(mob.uuid()).isEmpty(), () -> {
            server.check(!mod.skillEngine().state().hasActiveGcd(mob.uuid()), "The dead mob still has skill state");
            force(spot, false);
        });
    }

    void chunkReloadRegistersMobOnce() {
        Position spot = chunkCenter(2010);
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            mob = spawn("gt_cow", spot);
            mod.skillEngine().state().setGcd(mob.uuid(), 72_000);
            force(spot, false);
        });
        when("the chunk is unloaded", () -> !loaded(spot) && world().entity(mob.uuid()).isEmpty(), () -> {
            server.check(mod.mobManager().get(mob.uuid()) == null, "The unloaded mob is still registered");
            server.check(!mod.skillEngine().state().hasActiveGcd(mob.uuid()), "The unloaded mob still has skill state");
            force(spot, true);
        });
        when("the mob is back", () -> world().entity(mob.uuid()).isPresent(), () -> {
            ActiveFabricMob active = mod.mobManager().get(mob.uuid());
            server.check(active != null, "The reloaded mob is not registered");
            server.check(active.entity().handle() == world().entity(mob.uuid()).orElseThrow().handle(), "The old entity is still registered");
            server.check(LOADS.getOrDefault(mob.uuid(), 0) == 1, "~onLoad ran " + LOADS.get(mob.uuid()) + " times");
            active.entity().remove();
            server.check(mod.mobManager().get(mob.uuid()) == null, "The removed mob is still registered");
            force(spot, false);
        });
    }

    void dimensionChangeKeepsMobAndState() {
        Position spot = chunkCenter(2030);
        String target = (int) spot.x() + " " + (int) spot.z();
        force(spot, true);
        mod.platform().dispatchCommand("execute in " + NETHER + " run forceload add " + target);
        when("both chunks are loaded", () -> loaded(spot) && FabricAdapters.entitiesLoaded(world(NETHER), spot.x(), spot.z(), 0), () -> {
            buildPen(spot);
            mob = spawn("gt_cow", spot);
            mod.skillEngine().state().setGcd(mob.uuid(), 72_000);
            mod.platform().dispatchCommand("execute in " + NETHER + " run tp " + mob.uuid() + " "
                    + spot.x() + " " + GROUND + " " + spot.z());
        });
        when("the mob is in the nether", () -> world(NETHER).entity(mob.uuid()).isPresent(), () -> {
            ActiveFabricMob active = mod.mobManager().get(mob.uuid());
            server.check(active != null, "The mob is not registered after the dimension change");
            server.check(active.entity().handle() == world(NETHER).entity(mob.uuid()).orElseThrow().handle(),
                    "The entity of the old dimension is still registered");
            server.check(mod.skillEngine().state().hasActiveGcd(mob.uuid()), "The skill state got lost in the dimension change");
            active.entity().remove();
            server.check(!mod.skillEngine().state().hasActiveGcd(mob.uuid()), "The removed mob still has skill state");
            mod.platform().dispatchCommand("execute in " + NETHER + " run forceload remove " + target);
            force(spot, false);
        });
    }

    void hitTriggersMatchPaper() {
        Position spot = chunkCenter(2040);
        PlatformLivingEntity[] fighter = new PlatformLivingEntity[1];
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            fighter[0] = spawn("gt_fighter", spot);
            mob = spawn("gt_victim", spot);
            mob.maxHealth(100);
            mob.health(100);
            mob.damage(1, null);
            server.check(HITS.isEmpty(), "Damage without an attacker ran " + HITS);
        });
        pause(30);
        run(() -> {
            mob.damage(1, fighter[0]);
            server.check(HITS.equals(List.of("damaged by other", "attack by other")), "A melee hit ran " + HITS);
            HITS.clear();
        });
        pause(30);
        run(() -> {
            mod.skillEngine().executeStep(SkillStep.parse("damage{a=1} @target"), new CoreSkillContext(fighter[0], mob));
            server.check(HITS.equals(List.of("damaged by other")), "Skill damage ran " + HITS);
            HITS.clear();
            mod.skillEngine().executeStep(SkillStep.parse("potion{type=SLOW;d=600} @target"), new CoreSkillContext(fighter[0], mob));
            mod.platform().dispatchCommand("execute if data entity " + mob.uuid()
                    + " active_effects[{id:\"minecraft:slowness\"}] run tag " + mob.uuid() + " add gt_slowed");
            server.check(FabricAdapters.livingWithTag(world(), "gt_slowed").contains(mob.uuid()), "potion{type=SLOW} gave no slowness");
        });
        pause(30);
        run(() -> {
            mob.damage(10_000, fighter[0]);
            server.check(HITS.equals(List.of("damaged by other", "attack by other", "death by other")), "The killing hit ran " + HITS);
            server.check(mob.health() <= 0, "A heal line revived the dead mob");
            fighter[0].remove();
            force(spot, false);
        });
    }

    void spawnerKeepsItsLimit() {
        Position spot = chunkCenter(2020);
        Position away = chunkCenter(2500);
        player = server.joinPlayer();
        player.teleport(spot);
        force(spot, true);
        when("the spawner chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            spawners("gt_camp", "gt_cow", spot);
        });
        when("the spawner is full", () -> alive("gt_camp").size() == 2, () -> { });
        pause(60);
        run(() -> {
            checkCamp("before the chunk reload");
            player.teleport(away);
            force(spot, false);
        });
        when("the spawner chunk is unloaded", () -> !loaded(spot) && tagged("gt_camp").isEmpty(), () -> {
            server.check(alive("gt_camp").size() == 2, "The limit changed while the chunk was unloaded: " + alive("gt_camp"));
            force(spot, true);
            player.teleport(spot);
        });
        when("the spawner mobs are back", () -> tagged("gt_camp").size() == 2, () -> { });
        pause(60);
        run(() -> {
            checkCamp("after the chunk reload");
            mod.spawnerManager().apply(FabricDefinitions.empty());
            server.check(mod.spawnerManager().spawners().isEmpty(), "The removed spawner is still known");
            spawners("gt_camp", "gt_cow", spot);
        });
        pause(60);
        run(() -> {
            checkCamp("after the spawner was removed and added again");
            world().entity(alive("gt_camp").iterator().next()).orElseThrow().remove();
            server.check(alive("gt_camp").size() == 1, "The removed mob still counts");
        });
        when("the spawner replaced the removed mob", () -> alive("gt_camp").size() == 2, () -> {
            checkCamp("after replacing a mob");
            spawners("gt_fleeting", "gt_ghost", spot);
        });
        pause(100);
        run(() -> {
            server.check(alive("gt_fleeting").isEmpty(), "Mobs that removed themselves still count: " + alive("gt_fleeting"));
            mod.spawnerManager().apply(FabricDefinitions.empty());
            player.remove();
            force(spot, false);
        });
    }

    private void buildPen(Position spot) {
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

    private void force(Position spot, boolean forced) {
        server.forceChunk(chunk(spot.x()), chunk(spot.z()), forced);
    }

    private void checkCamp(String moment) {
        server.check(alive("gt_camp").equals(tagged("gt_camp")) && alive("gt_camp").size() == 2,
                "Wrong spawner count " + moment + ": counted " + alive("gt_camp") + ", in the world " + tagged("gt_camp"));
    }

    private void when(String name, BooleanSupplier ready, Runnable action) {
        steps.add(new Step(name, ready, action));
    }

    private void run(Runnable action) {
        when("now", () -> true, action);
    }

    private void pause(int ticks) {
        int[] left = {ticks};
        when("the pause is over", () -> left[0]-- <= 0, () -> { });
    }

    private void spawners(String id, String mobId, Position spot) {
        SpawnerDefinition definition = new SpawnerDefinition(id, mobId, WORLD, spot.x(), spot.y(), spot.z(), 2, 1, 2, 32);
        mod.spawnerManager().apply(new FabricDefinitions<>(Map.of(id, definition), Map.of()));
    }

    private PlatformLivingEntity spawn(String mobId, Position spot) {
        MobDefinition definition = mod.mobRegistry().get(mobId);
        PlatformLivingEntity living = (PlatformLivingEntity) world().spawn(definition.type, spot).orElseThrow();
        mod.mobManager().register(living.uuid(), definition, living);
        return living;
    }

    private Set<UUID> alive(String spawnerId) {
        return new HashSet<>(mod.spawnerManager().spawners().get(spawnerId).alive());
    }

    private Set<UUID> tagged(String spawnerId) {
        return FabricAdapters.livingWithTag(world(), FabricSpawnerManager.tagOf(spawnerId));
    }

    private boolean loaded(Position spot) {
        return FabricAdapters.entitiesLoaded(world(), spot.x(), spot.z(), 0);
    }

    private PlatformWorld world() {
        return world(WORLD);
    }

    private PlatformWorld world(String key) {
        return mod.platform().world(key).orElseThrow();
    }

    private static MobDefinition mob(String id, String yaml) {
        return MobDefinitionParser.parse(id, YamlConfig.load(yaml), warning -> {
            throw new IllegalStateException(warning);
        });
    }

    private static Position chunkCenter(int chunk) {
        return new Position(WORLD, chunk * 16 + 8, GROUND, 8, 0, 0);
    }

    private static int chunk(double coordinate) {
        return (int) Math.floor(coordinate) >> 4;
    }

    interface GameServer {
        void forceChunk(int chunkX, int chunkZ, boolean forced);

        PlatformEntity joinPlayer();

        void check(boolean condition, String message);

        void succeed();
    }
}
