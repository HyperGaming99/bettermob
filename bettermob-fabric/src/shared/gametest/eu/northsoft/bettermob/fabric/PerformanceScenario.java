package eu.northsoft.bettermob.fabric;

import com.sun.management.ThreadMXBean;
import eu.northsoft.bettermob.mob.MobDefinition;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.skill.SkillStep;
import eu.northsoft.bettermob.skill.core.CoreSkillContext;
import eu.northsoft.bettermob.util.ReloadReport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

final class PerformanceScenario extends GameScript {
    private static final boolean ENABLED = System.getenv("BETTERMOB_BENCHMARK") != null;
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final int FIRST_CHUNK = 2100;
    private static final int CHUNKS = 5;
    private static final int ROUNDS = 7;
    private static final int MAX_IDLE_BYTES = 100;
    private static final String TYPICAL = """
            Type: COW
            Skills:
              - skill{s=bench_pulse} ~onTimer:20
              - heal{a=1} @self ~onDamaged
              - gt_nothing @self ~onHealth<50%
            Phases:
              - Health: '<30%'
                Skills:
                  - skill{s=bench_pulse} ~onTimer:10
            """;
    private static final String PULSE = """
            bench_pulse:
              Conditions:
                - chance{c=1}
              Skills:
                - potion{type=speed;d=40} @self
                - delay 5
                - heal{a=1} @EIR{r=5;limit=3;conditions=[ - isPlayer{} false ]}
            """;

    private final List<PlatformLivingEntity> living = new ArrayList<>();
    private final FabricScheduler scheduler = (FabricScheduler) mod.platform().scheduler();

    private record Pack(FabricPackScanner scanner, FabricItemRegistry items, FabricDropRegistry drops,
                        FabricSkillRegistry skills, FabricMobRegistry mobs, FabricSpawnerManager spawners) {
        ReloadReport reload(FabricMobManager manager) {
            return FabricReload.run(scanner, items, drops, skills, mobs, spawners, manager);
        }

        void delete() {
            PerformanceScenario.delete(scanner.dataFolder());
        }
    }

    PerformanceScenario(GameServer server) {
        super(server);
        mod.skillEngine().registerMechanic("gt_nothing", (context, target, params) -> { });
    }

    void reloadsLeaveNothingBehind() {
        Position spot = chunkCenter(FIRST_CHUNK + 20);
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            Pack pack = pack(50);
            for (int i = 0; i < 30; i++) living.add(spawnAs(pack.mobs().get("bench_" + i), spot));
            pack.reload(mod.mobManager());
            int mobs = mod.mobManager().activeMobs().size();
            int tasks = scheduler.pending();
            for (int i = 0; i < 100; i++) {
                ReloadReport report = pack.reload(mod.mobManager());
                server.check(!report.isRejected(), "A reload was rejected: " + report.errors());
            }
            server.check(mod.mobManager().activeMobs().size() == mobs, "The reloads changed the number of mobs");
            server.check(scheduler.pending() == tasks, "The reloads changed the number of waiting tasks");
            server.check(pack.mobs().all().size() == 50 && pack.skills().ids().size() == 50, "The reloads changed the number of definitions");
            living.forEach(entity -> server.check(mod.mobManager().get(entity.uuid()).entity() == entity, "A reload registered a mob again"));
            living.forEach(PlatformLivingEntity::remove);
            living.forEach(entity -> server.check(mod.mobManager().get(entity.uuid()) == null, "A removed mob is still registered"));
            pack.delete();
            force(spot, false);
        });
    }

    void idleMobsCreateAlmostNoGarbage() {
        Position spot = chunkCenter(FIRST_CHUNK + 30);
        force(spot, true);
        when("the chunk is loaded", () -> loaded(spot), () -> {
            buildPen(spot);
            Map<UUID, ActiveFabricMob> others = Map.copyOf(mod.mobManager().activeMobs());
            mod.mobManager().activeMobs().clear();
            MobDefinition definition = mob("bench_plain", "Type: COW\n");
            for (int i = 0; i < 30; i++) living.add(spawnAs(definition, spot));
            double bytes = measure(300, mod.mobManager()::tick)[3] / living.size();
            living.forEach(PlatformLivingEntity::remove);
            mod.mobManager().activeMobs().putAll(others);
            server.check(bytes <= MAX_IDLE_BYTES, "A mob without skills creates " + Math.round(bytes) + " bytes per tick");
            force(spot, false);
        });
    }

    void measureBaseline() {
        if (!ENABLED) {
            run(() -> { });
            return;
        }
        eachChunk(spot -> force(spot, true));
        when("the chunks are loaded", () -> allLoaded(), () -> {
            eachChunk(this::buildPen);
            loadPulse();
            report("tick without mobs", measure(20_000, this::tickOnce), 1, "tick");
        });
        for (int count : new int[]{100, 500, 1000}) {
            run(() -> populate("bench_plain", "Type: COW\n", count));
            run(() -> reportTicks(count + " mobs without skills", count));
            run(() -> populate("bench_typical", TYPICAL, count));
            run(() -> reportTicks(count + " typical mobs", count));
        }
        run(this::measureLines);
        run(this::measureMemoryPerMob);
        run(this::measureReloads);
        pause(40);
        run(() -> {
            log("left at the end: %d waiting tasks, %d mobs, %d cooldowns", scheduler.pending(),
                    mod.mobManager().activeMobs().size(), mod.skillEngine().state().cooldownCount());
            eachChunk(spot -> force(spot, false));
        });
    }

    private void tickOnce() {
        scheduler.tick();
        mod.spawnerManager().tick();
        mod.mobManager().tick();
    }

    private void measureLines() {
        PlatformLivingEntity caster = living.get(0);
        for (String line : List.of("gt_nothing @self", "gt_nothing @self ?health{h=>50%}", "gt_nothing @EIR{r=5}",
                "gt_nothing @EIR{r=5;conditions=[ - isPlayer{} false ]}", "skill{s=[ - gt_nothing - gt_nothing ]}")) {
            SkillStep step = SkillStep.parse(line);
            report("line " + line, measure(20_000, () -> mod.skillEngine().executeStep(step, new CoreSkillContext(caster))), 1, "run");
        }
    }

    private void measureMemoryPerMob() {
        long with = usedHeap();
        Map<Object, ActiveFabricMob> kept = new HashMap<>(mod.mobManager().activeMobs());
        int count = kept.size();
        kept.clear();
        mod.mobManager().activeMobs().clear();
        long without = usedHeap();
        log("memory of BetterMob per living mob: %d bytes (%d mobs)", (with - without) / count, count);
        living.forEach(PlatformLivingEntity::remove);
        living.clear();
    }

    private void measureReloads() {
        for (int size : new int[]{10, 100, 1000}) {
            long before = usedHeap();
            Pack pack = pack(size);
            pack.reload(mod.mobManager());
            long loaded = usedHeap();
            double[] millis = new double[ROUNDS];
            double[] clock = new double[ROUNDS];
            for (int round = -3; round < ROUNDS; round++) {
                long started = System.nanoTime();
                long start = THREADS.getCurrentThreadCpuTime();
                pack.reload(mod.mobManager());
                if (round < 0) continue;
                millis[round] = (THREADS.getCurrentThreadCpuTime() - start) / 1e6;
                clock[round] = (System.nanoTime() - started) / 1e6;
            }
            for (int i = 0; i < 100; i++) pack.reload(mod.mobManager());
            long after = usedHeap();
            pack.delete();
            Arrays.sort(millis);
            Arrays.sort(clock);
            log("reload with %d mobs, skills, items and drop tables each: %.1f ms (%.1f to %.1f), by the clock %.1f ms, definitions %d KB, heap after 110 reloads %+d KB",
                    size, millis[ROUNDS / 2], millis[0], millis[ROUNDS - 1], clock[ROUNDS / 2], (loaded - before) / 1024, (after - loaded) / 1024);
        }
    }

    private double[] measure(int repeats, Runnable work) {
        for (int i = 0; i < repeats * 3; i++) work.run();
        double[] nanos = new double[ROUNDS];
        double[] bytes = new double[ROUNDS];
        for (int round = 0; round < ROUNDS; round++) {
            long allocated = THREADS.getCurrentThreadAllocatedBytes();
            long start = THREADS.getCurrentThreadCpuTime();
            for (int i = 0; i < repeats; i++) work.run();
            nanos[round] = (THREADS.getCurrentThreadCpuTime() - start) / (double) repeats;
            bytes[round] = (THREADS.getCurrentThreadAllocatedBytes() - allocated) / (double) repeats;
        }
        Arrays.sort(nanos);
        Arrays.sort(bytes);
        return new double[]{nanos[ROUNDS / 2], nanos[0], nanos[ROUNDS - 1], bytes[ROUNDS / 2]};
    }

    private void report(String name, double[] result, int divisor, String unit) {
        log("%s: %.1f us (%.1f to %.1f), %.0f bytes; per %s %.0f ns, %.0f bytes", name, result[0] / 1e3, result[1] / 1e3, result[2] / 1e3,
                result[3], unit, result[0] / divisor, result[3] / divisor);
    }

    private void reportTicks(String name, int mobs) {
        report(name, measure(300, this::tickOnce), mobs, "mob and tick");
        double[] worst = new double[ROUNDS];
        for (int round = 0; round < ROUNDS; round++) {
            for (int i = 0; i < 100; i++) {
                long start = THREADS.getCurrentThreadCpuTime();
                tickOnce();
                worst[round] = Math.max(worst[round], (THREADS.getCurrentThreadCpuTime() - start) / 1e3);
            }
        }
        Arrays.sort(worst);
        log("%s, most expensive tick of 100: %.0f us (%.0f to %.0f)", name, worst[ROUNDS / 2], worst[0], worst[ROUNDS - 1]);
    }

    private static void log(String text, Object... values) {
        BetterMobFabricMod.LOGGER.info("Baseline: {}", String.format(Locale.ROOT, text, values));
    }

    private static long usedHeap() {
        for (int i = 0; i < 3; i++) System.gc();
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private void populate(String id, String yaml, int count) {
        living.forEach(PlatformLivingEntity::remove);
        living.clear();
        MobDefinition definition = mob(id, yaml);
        for (int i = 0; i < count; i++) {
            Position center = benchChunk(i % (CHUNKS * CHUNKS));
            living.add(spawnAs(definition, new Position(WORLD, center.x() + i / 25 % 7 * 1.8 - 5.4, GROUND, center.z() + i / 175 * 1.8 - 5.4, 0, 0)));
        }
    }

    private PlatformLivingEntity spawnAs(MobDefinition definition, Position spot) {
        PlatformLivingEntity entity = (PlatformLivingEntity) world().spawn(definition.type, spot).orElseThrow();
        mod.mobManager().register(entity.uuid(), definition, entity);
        return entity;
    }

    private static Position benchChunk(int index) {
        return new Position(WORLD, (FIRST_CHUNK + index % CHUNKS) * 16 + 8, GROUND, index / CHUNKS * 16 + 8, 0, 0);
    }

    private void eachChunk(Consumer<Position> action) {
        for (int i = 0; i < CHUNKS * CHUNKS; i++) action.accept(benchChunk(i));
    }

    private boolean allLoaded() {
        for (int i = 0; i < CHUNKS * CHUNKS; i++) {
            if (!loaded(benchChunk(i))) return false;
        }
        return true;
    }

    private void loadPulse() {
        try {
            Path data = Files.createTempDirectory("bettermob-pulse");
            write(data.resolve("skills/pulse.yml"), PULSE);
            mod.skillRegistry().apply(new FabricSkillRegistry(new FabricPackScanner(data)).read(error -> server.check(false, error.toString())));
            delete(data);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private Pack pack(int size) {
        try {
            Path data = Files.createTempDirectory("bettermob-pack");
            Files.createDirectories(data.resolve("mobs"));
            for (int i = 0; i < size; i++) {
                write(data.resolve("packs/bench/Mobs/bench_" + i + ".yml"), "Display: 'Mob " + i + "'\nHealth: 40\n" + TYPICAL);
                write(data.resolve("packs/bench/Skills/bench_" + i + ".yml"), PULSE.replace("bench_pulse", "bench_" + i));
                write(data.resolve("packs/bench/Items/bench_" + i + ".yml"), "item_" + i + ":\n  Id: diamond\n  Display: 'Item " + i + "'\n  Lore:\n    - 'A line'\n");
                write(data.resolve("packs/bench/DropTables/bench_" + i + ".yml"), "table_" + i + ":\n  Drops:\n    - item_" + i + " 1to3 0.5\n    - exp 5 1\n");
            }
            FabricPackScanner scanner = new FabricPackScanner(data);
            FabricItemRegistry items = new FabricItemRegistry(scanner);
            Pack pack = new Pack(scanner, items, new FabricDropRegistry(scanner, items), new FabricSkillRegistry(scanner),
                    new FabricMobRegistry(scanner), new FabricSpawnerManager(mod, data.resolve("spawners.yml")));
            pack.mobs().load();
            return pack;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void delete(Path folder) {
        try (Stream<Path> files = Files.walk(folder)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
