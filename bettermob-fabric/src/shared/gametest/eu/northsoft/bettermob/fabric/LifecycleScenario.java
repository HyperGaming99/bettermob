package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.mob.MobDefinition;
import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.skill.SkillStep;
import eu.northsoft.bettermob.skill.core.CoreSkillContext;
import eu.northsoft.bettermob.spawner.SpawnerDefinition;
import net.fabricmc.loader.api.FabricLoader;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

final class LifecycleScenario extends GameScript {
    private static final Map<UUID, Integer> LOADS = new ConcurrentHashMap<>();
    private static final List<String> HITS = new CopyOnWriteArrayList<>();
    private static final List<String> TASKS = new CopyOnWriteArrayList<>();
    private static final List<String> CLICKS = new CopyOnWriteArrayList<>();
    private static final Set<String> FOREIGN_THREADS = ConcurrentHashMap.newKeySet();
    private static final AtomicLong SOAK_STEPS = new AtomicLong();
    private static final int SOAK_MOBS = 30;
    private static final int SOAK_TICKS = Integer.parseInt(System.getenv().getOrDefault("BETTERMOB_SOAK_TICKS", "600"));

    private PlatformLivingEntity mob;
    private PlatformEntity player;

    LifecycleScenario(GameServer server) {
        super(server);
        mod.skillEngine().registerMechanic("gt_loaded", (context, target, params) ->
                LOADS.merge(context.caster().uuid(), 1, Integer::sum));
        mod.skillEngine().registerMechanic("gt_hit", (context, target, params) ->
                HITS.add(params.get("e") + (context.trigger() == null ? "" : " by other")));
        mod.skillEngine().registerMechanic("gt_task", (context, target, params) -> TASKS.add(params.get("e")));
        mod.skillEngine().registerMechanic("gt_click", (context, target, params) -> CLICKS.add(context.trigger().name()));
        mod.skillEngine().registerMechanic("gt_broken", (context, target, params) -> {
            throw new IllegalStateException("broken on purpose");
        });
        Thread serverThread = Thread.currentThread();
        mod.skillEngine().registerMechanic("gt_step", (context, target, params) -> {
            SOAK_STEPS.incrementAndGet();
            if (Thread.currentThread() != serverThread) FOREIGN_THREADS.add(Thread.currentThread().toString());
        });
        Map<String, MobDefinition> mobs = new LinkedHashMap<>();
        mobs.put("gt_clicked", mob("gt_clicked", "Type: COW\nSkills:\n  - gt_click ~onInteract\n"));
        mobs.put("gt_model", mob("gt_model", """
                Type: COW
                Model: demon_knight
                Skills:
                  - gt_task{e=model mob} ~onTimer:5
                Phases:
                  - Health: '<50%'
                    Model: blue_wizard
                    Skills:
                      - gt_task{e=model mob} ~onTimer:5
                """));
        mobs.put("gt_saved", mob("gt_saved", "Type: COW\nModel: demon_knight\n"));
        mobs.put("gt_soak", mob("gt_soak", """
                Type: COW
                Skills:
                  - gt_step ~onSpawn
                  - gt_step ~onLoad
                  - skill{s=[ - gt_step - delay 3 - gt_step ]} ~onTimer:10
                  - damage{a=1;cd=1} @EIR{r=4;limit=1;conditions=[ - isCaster{} false ]} ~onTimer:20
                  - gt_step ~onDamaged
                  - heal{a=1} @self ~onDamaged
                  - skill{s=[ - gt_step - delay 30 - gt_step{cd=600} ]} ~onDeath
                """));
        mobs.put("gt_worker", mob("gt_worker", "Type: COW\nSkills:\n  - gt_broken ~onTimer:5\n  - gt_task{e=timer} ~onTimer:5\n"
                + "  - skill{s=[ - gt_task{e=death} - delay 30 - gt_task{e=after death} ]} ~onDeath\n"));
        mobs.put("gt_fighter", mob("gt_fighter", "Type: COW\nSkills:\n  - gt_hit{e=attack} ~onAttack\n"));
        mobs.put("gt_victim", mob("gt_victim", "Type: COW\nHealth: 100\nSkills:\n  - gt_hit{e=damaged} ~onDamaged\n  - heal{a=5} @self ~onDamaged\n  - gt_hit{e=death} ~onDeath\n  - heal{a=5} @self ~onDeath\n"));
        mobs.put("gt_cow", mob("gt_cow", "Type: COW\nSkills:\n  - gt_loaded @self ~onLoad\n"));
        mobs.put("gt_ghost", mob("gt_ghost", "Type: COW\nSkills:\n  - remove @self ~onSpawn\n"));
        mod.mobRegistry().apply(new FabricDefinitions<>(mobs, Map.of()));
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

    void tasksFollowTheMobAndTheServerThread() {
        Position spot = chunkCenter(2050);
        Thread[] threads = new Thread[2];
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            server.check(world().spawn("not_a_mob", spot).isEmpty(), "An unknown mob type spawned something");
            mob = spawn("gt_worker", spot);
        });
        when("a line after a failing one ran", () -> TASKS.contains("timer"), () -> {
            threads[0] = Thread.currentThread();
            Thread.startVirtualThread(() -> mod.platform().scheduler().runGlobal(() -> threads[1] = Thread.currentThread()));
            mob.damage(10_000, null);
            server.check(TASKS.contains("death"), "~onDeath did not run");
        });
        when("the task of the other thread ran", () -> threads[1] != null, () ->
                server.check(threads[0] == threads[1], "A task of another thread ran on " + threads[1]));
        pause(40);
        run(() -> {
            server.check(TASKS.contains("after death"), "The delayed line of ~onDeath did not run: " + TASKS);
            force(spot, false);
        });
    }

    void modelsAreOptionalAndNeverPileUp() {
        Position spot = chunkCenter(2080);
        boolean installed = FabricLoader.getInstance().isModLoaded("bettermodel");
        BetterMobFabricMod.LOGGER.info("BetterModel is {}", installed ? "installed" : "not installed");
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            mob = spawn("gt_model", spot);
            mob.maxHealth(100);
            mob.health(100);
        });
        when("the mob shows its model", () -> shownModels().equals(installed ? List.of("demon_knight") : List.of()), () -> mob.damage(60, null));
        when("the phase replaced the model", () -> shownModels().equals(installed ? List.of("blue_wizard") : List.of()), () -> TASKS.remove("model mob"));
        when("the skills of the mob run", () -> TASKS.contains("model mob"), () -> force(spot, false));
        when("the chunk is unloaded", () -> !loaded(spot) && world().entity(mob.uuid()).isEmpty(), () -> force(spot, true));
        when("the mob is back", () -> world().entity(mob.uuid()).isPresent(), () -> { });
        pause(FabricModels.REFRESH_TICKS * 2);
        when("the mob shows only the model of its phase", () -> shownModels().equals(installed ? List.of("blue_wizard") : List.of()), () -> {
            world().entity(mob.uuid()).orElseThrow().remove();
            force(spot, false);
        });
    }

    void modelsAreOptionalAndSurviveReloads() {
        Position spot = chunkCenter(2090);
        boolean installed = FabricLoader.getInstance().isModLoaded("bettermodel");
        List<String> own = installed ? List.of("demon_knight") : List.of();
        List<String> other = installed ? List.of("blue_wizard") : List.of();
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            mob = spawn("gt_saved", spot);
        });
        when("the mob shows its model", () -> shownModels().equals(own), () -> changeModel("blue_wizard"));
        settle();
        run(() -> {
            server.check(shownModels().equals(other), "model{} shows " + shownModels());
            force(spot, false);
        });
        when("the chunk is unloaded", () -> !loaded(spot) && world().entity(mob.uuid()).isEmpty(), () -> force(spot, true));
        when("the mob is back", () -> world().entity(mob.uuid()).isPresent(), () -> { });
        settle();
        run(() -> {
            server.check(shownModels().equals(own), "After the chunk reload the mob shows " + shownModels());
            if (installed) mod.platform().dispatchCommand("bettermodel reload");
        });
        settle();
        run(() -> {
            server.check(shownModels().equals(own), "After /bettermodel reload the mob shows " + shownModels());
            if (installed) mod.platform().dispatchCommand("bettermodel reload");
            changeModel("blue_wizard");
        });
        settle();
        run(() -> {
            server.check(shownModels().equals(other), "After a change during /bettermodel reload the mob shows " + shownModels());
            world().entity(mob.uuid()).orElseThrow().remove();
            force(spot, false);
        });
    }

    private void changeModel(String modelId) {
        mod.skillEngine().executeStep(SkillStep.parse("model{mid=" + modelId + "}"),
                new CoreSkillContext(mod.mobManager().get(mob.uuid()).entity()));
    }

    private List<String> shownModels() {
        if (!FabricLoader.getInstance().isModLoaded("bettermodel")) return List.of();
        try {
            Object registry = Class.forName("kr.toxicity.model.api.BetterModel").getMethod("registryOrNull", UUID.class).invoke(null, mob.uuid());
            if (registry == null) return List.of();
            List<String> names = new ArrayList<>();
            for (Object tracker : (Collection<?>) registry.getClass().getMethod("trackers").invoke(registry)) {
                names.add((String) tracker.getClass().getMethod("name").invoke(tracker));
            }
            return names;
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
    }

    void commandsReachPlayersAndSpawnMobs() {
        Position spot = chunkCenter(2140);
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            player = server.joinPlayer();
            server.check(!server.sentCommandTree(player).contains("bettermob"), "A player without permission got /bettermob");
            server.setGamemaster(player, true);
            server.check(server.sentCommandTree(player).contains("bettermob"), "A game master did not get /bettermob");
            server.askForSuggestions(player, "/bettermob spawn gt_cli");
            server.askForSuggestions(player, "/bettermob spawn clicked");
        });
        when("the player got suggestions", () -> server.sentSuggestions(player).size() > 1, () -> {
            var suggestions = server.sentSuggestions(player);
            server.check(suggestions.equals(List.of("gt_clicked", "gt_clicked")), "Wrong suggestions: " + suggestions);
            server.setGamemaster(player, false);
            player.remove();
            mod.platform().dispatchCommand("execute in " + WORLD + " positioned " + spot.x() + " " + spot.y() + " " + spot.z()
                    + " run bettermob spawn gt_clicked");
            Set<UUID> spawned = FabricAdapters.livingWithTag(world(), FabricMobTags.tag("gt_clicked"));
            server.check(spawned.stream().anyMatch(id -> mod.mobManager().get(id) != null
                    && mod.mobManager().get(id).entity().position().distanceSquared(spot) < 100), "/bettermob spawn spawned no mob");
            spawned.forEach(id -> world().entity(id).orElseThrow().remove());
            force(spot, false);
        });
    }

    void rightClickRunsInteractOnce() {
        Position spot = chunkCenter(2070);
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            mob = spawn("gt_clicked", spot);
            player = server.joinPlayer();
            player.teleport(spot);
            server.rightClick(player, mob);
            server.check(CLICKS.size() == 1, "One right click ran ~onInteract " + CLICKS.size() + " times");
            mob.remove();
            player.remove();
            force(spot, false);
        });
    }

    void longRunLeavesNothingBehind() {
        Position spot = chunkCenter(2060);
        FabricScheduler scheduler = (FabricScheduler) mod.platform().scheduler();
        int[] state = new int[2];
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> buildPen(spot));
        when("the long run is over", () -> {
            keepWaiting();
            state[1] = Math.max(state[1], scheduler.pending());
            return soakTick(spot, scheduler, state[0]++);
        }, () -> force(spot, true));
        when("the chunk is loaded again", () -> loaded(spot), () -> soakMobs().forEach(living -> living.entity().remove()));
        when("no mob is left", () -> soakMobs().isEmpty(), () -> { });
        when("no task is left", () -> scheduler.pending() == 0, () -> { });
        when("no cooldown is left", () -> mod.skillEngine().state().cooldownCount() == 0, () -> {
            server.check(FOREIGN_THREADS.isEmpty(), "Skills ran outside the server thread: " + FOREIGN_THREADS);
            BetterMobFabricMod.LOGGER.info("Long run: {} ticks, {} skill steps, at most {} waiting tasks", SOAK_TICKS, SOAK_STEPS, state[1]);
            force(spot, false);
        });
    }

    private boolean soakTick(Position spot, FabricScheduler scheduler, int tick) {
        if (tick % 2000 == 400) force(spot, false);
        if (tick % 2000 == 500) force(spot, true);
        if (loaded(spot)) {
            List<ActiveFabricMob> living = soakMobs();
            if (tick % 20 == 0) {
                for (int i = living.size(); i < SOAK_MOBS; i++) spawn("gt_soak", spot);
            }
            if (tick % 50 == 0) {
                living.stream().limit(3).forEach(target -> target.entity().damage(10_000, null));
                living.stream().skip(3).limit(2).forEach(target -> target.entity().remove());
            }
            if (tick % 5 == 0 && !living.isEmpty()) {
                PlatformLivingEntity target = living.get(tick % living.size()).entity();
                Thread.startVirtualThread(() -> scheduler.runOwned(target, () ->
                        mod.skillEngine().executeStep(SkillStep.parse("gt_step"), new CoreSkillContext(target))));
            }
        }
        return tick >= SOAK_TICKS;
    }

    private List<ActiveFabricMob> soakMobs() {
        return mod.mobManager().activeMobs().values().stream().filter(active -> active.definition().id.equals("gt_soak")).toList();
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

    private void checkCamp(String moment) {
        server.check(alive("gt_camp").equals(tagged("gt_camp")) && alive("gt_camp").size() == 2,
                "Wrong spawner count " + moment + ": counted " + alive("gt_camp") + ", in the world " + tagged("gt_camp"));
    }

    private void spawners(String id, String mobId, Position spot) {
        SpawnerDefinition definition = new SpawnerDefinition(id, mobId, WORLD, spot.x(), spot.y(), spot.z(), 2, 1, 2, 32);
        mod.spawnerManager().apply(new FabricDefinitions<>(Map.of(id, definition), Map.of()));
    }

    private Set<UUID> alive(String spawnerId) {
        return new HashSet<>(mod.spawnerManager().spawners().get(spawnerId).alive());
    }

    private Set<UUID> tagged(String spawnerId) {
        return FabricAdapters.livingWithTag(world(), FabricSpawnerManager.tagOf(spawnerId));
    }
}
