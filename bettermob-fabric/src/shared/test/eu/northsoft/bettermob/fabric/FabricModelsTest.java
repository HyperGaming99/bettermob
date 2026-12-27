package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.mob.MobDefinition;
import eu.northsoft.bettermob.mob.MobDefinitionParser;
import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.PlatformWorld;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.platform.Vec3;
import eu.northsoft.bettermob.platform.YamlConfig;
import eu.northsoft.bettermob.skill.core.CoreSkillEngine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricModelsTest {
    public static final class Api {
        static final Map<String, Renderer> LOADED = new ConcurrentHashMap<>();
        static boolean starting;

        public static Renderer modelOrNull(String id) {
            if (starting) throw new NullPointerException("BetterModel hasn't been initialized yet!");
            return LOADED.get(id);
        }

        public static Registry registryOrNull(UUID uuid) {
            return new Registry();
        }
    }

    public static final class Registry {
        public Collection<Tracker> trackers() {
            return Tracker.OPEN;
        }
    }

    public static final class ChangedApi {}

    public record Wrapped(Object entity) {}

    public static final class Wrapper {
        public static Wrapped wrap(Number unrelated) {
            throw new AssertionError(unrelated);
        }

        public static Object wrap(PlatformLivingEntity tooSpecific) {
            throw new ClassCastException("BetterModel only takes the result for a plain entity");
        }

        public static Wrapped wrap(PlatformEntity entity) {
            return new Wrapped(entity);
        }

        public static Object wrap(Mob tooSpecific) {
            throw new ClassCastException("BetterModel only takes the result for a plain entity");
        }
    }

    public record Renderer(String id, boolean broken) {
        public Tracker getOrCreate(Wrapped entity) {
            if (broken) throw new IllegalStateException("broken model");
            Tracker tracker = new Tracker(id);
            Tracker.OPEN.add(tracker);
            return tracker;
        }
    }

    public static final class Tracker {
        static final List<Tracker> OPEN = new ArrayList<>();
        private final String id;

        private Tracker(String id) {
            this.id = id;
        }

        public void close() {
            OPEN.remove(this);
        }

        public boolean isClosed() {
            return !OPEN.contains(this);
        }
    }

    private final List<String> warnings = new ArrayList<>();
    private final Mob entity = new Mob();

    @AfterEach
    void reset() {
        Api.LOADED.clear();
        Api.starting = false;
        Tracker.OPEN.clear();
    }

    @Test
    void missingBetterModelIsExplainedOnceAndOnlyForMobsThatWantAModel() {
        FabricModels models = models(null, Api.class);
        ActiveFabricMob plain = mob("plain", "Type: ZOMBIE\n");
        plain.showModel(plain.definition().modelId, models);
        plain.refreshModel(models);
        assertEquals(List.of(), warnings);

        for (int i = 0; i < 3; i++) {
            ActiveFabricMob knight = mob("knight", "Type: ZOMBIE\nModel: knight_model\n");
            knight.showModel(knight.definition().modelId, models);
            knight.refreshModel(models);
        }
        assertEquals(List.of("BetterModel is not installed. Mobs appear without a model"), warnings);
    }

    @Test
    void incompatibleBetterModelNamesItsVersion() {
        FabricBetterModelService service = service("9.0.0", ChangedApi.class);
        assertFalse(service.available());
        assertNull(service.attach(entity, "knight"));
        assertTrue(service.problem().startsWith("BetterModel 9.0.0 does not fit this version of BetterMob"), service.problem());
        assertTrue(service.problem().contains("modelOrNull"), service.problem());
    }

    @Test
    void modelThatLoadsLateAppearsWithoutAFalseWarning() {
        FabricModels models = models("3.9.0", Api.class);
        ActiveFabricMob knight = mob("knight", "Type: ZOMBIE\nModel: knight_model\n");
        Api.starting = true;
        knight.showModel("knight_model", models);
        assertEquals(List.of(), shown());

        Api.starting = false;
        load("knight_model");
        knight.refreshModel(models);
        knight.refreshModel(models);
        assertEquals(List.of("knight_model"), shown());
        assertEquals(List.of(), warnings);
    }

    @Test
    void unknownModelIsExplainedAndFoundAfterAReload() {
        FabricModels models = models("3.9.0", Api.class);
        ActiveFabricMob knight = mob("knight", "Type: ZOMBIE\nModel: typo\n");
        knight.showModel("typo", models);
        knight.refreshModel(models);
        knight.refreshModel(models);
        assertEquals(List.of("BetterModel has no model 'typo' or has not loaded it yet. The mob appears without it until then"), warnings);

        load("typo");
        knight.refreshModel(models);
        assertEquals(List.of("typo"), shown());
    }

    @Test
    void modelClosedByBetterModelIsShownAgain() {
        FabricModels models = models("3.9.0", Api.class);
        load("knight_model");
        ActiveFabricMob knight = mob("knight", "Type: ZOMBIE\nModel: knight_model\n");
        knight.showModel("knight_model", models);
        Tracker.OPEN.clear();
        knight.refreshModel(models);
        assertEquals(List.of("knight_model"), shown());
    }

    @Test
    void phasesAndReloadsReplaceTheModelInsteadOfAddingOne() {
        FabricModels models = models("3.9.0", Api.class);
        load("calm", "angry", "new");
        String phases = "Phases:\n  - Health: '<50%'\n    Model: angry\n";
        ActiveFabricMob boss = mob("boss", "Type: ZOMBIE\nModel: calm\n" + phases);
        CoreSkillEngine engine = new CoreSkillEngine();
        boss.showModel("calm", models);

        entity.health = 40;
        boss.checkPhases(engine, models);
        assertEquals(List.of("angry"), shown());
        entity.health = 100;
        boss.checkPhases(engine, models);
        assertEquals(List.of("calm"), shown());

        boss.updateDefinition(definition("boss", "Type: ZOMBIE\nModel: new\n"), models);
        assertEquals(List.of("new"), shown());
    }

    @Test
    void modelsBetterModelRestoredFromTheWorldAreReplaced() {
        FabricModels models = models("3.9.0", Api.class);
        load("knight_model");
        Tracker.OPEN.add(new Tracker("saved"));
        ActiveFabricMob knight = mob("knight", "Type: ZOMBIE\nModel: knight_model\n");
        knight.showModel("knight_model", models);
        assertEquals(List.of("knight_model"), shown());

        Tracker.OPEN.add(new Tracker("restored later"));
        knight.refreshModel(models);
        assertEquals(List.of("knight_model"), shown());
    }

    @Test
    void mobWithoutAModelKeepsWhatAnotherModGaveIt() {
        FabricModels models = models("3.9.0", Api.class);
        Tracker.OPEN.add(new Tracker("from another mod"));
        ActiveFabricMob plain = mob("plain", "Type: ZOMBIE\n");
        plain.showModel(plain.definition().modelId, models);
        plain.refreshModel(models);
        assertEquals(List.of("from another mod"), shown());
        assertEquals(List.of(), warnings);
    }

    @Test
    void incompatibleVersionIsReportedEvenIfNoMobNamesAModel() {
        FabricModels models = models("9.0.0", ChangedApi.class);
        ActiveFabricMob plain = mob("plain", "Type: ZOMBIE\n");
        plain.showModel(plain.definition().modelId, models);
        plain.refreshModel(models);
        plain.refreshModel(models);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).startsWith("BetterModel 9.0.0 does not fit"), warnings.get(0));
    }

    @Test
    void failingLookupNamesTheError() {
        FabricModels models = models("3.9.0", Api.class);
        Api.starting = true;
        ActiveFabricMob knight = mob("knight", "Type: ZOMBIE\nModel: knight_model\n");
        knight.showModel("knight_model", models);
        knight.refreshModel(models);
        assertEquals(List.of("BetterModel could not look up the model 'knight_model': "
                + "java.lang.NullPointerException: BetterModel hasn't been initialized yet!"), warnings);
    }

    @Test
    void failingBetterModelDoesNotReachTheMob() {
        FabricModels models = models("3.9.0", Api.class);
        Api.LOADED.put("knight_model", new Renderer("knight_model", true));
        ActiveFabricMob knight = mob("knight", "Type: ZOMBIE\nModel: knight_model\n");
        knight.showModel("knight_model", models);
        knight.refreshModel(models);
        models.show(entity, "knight_model", null);
        assertEquals(List.of(), shown());
    }

    private FabricModels models(String version, Class<?> api) {
        return new FabricModels(service(version, api), warnings::add);
    }

    private static FabricBetterModelService service(String version, Class<?> api) {
        return new FabricBetterModelService(() -> Optional.ofNullable(version), new FabricBetterModelService.Names(api.getName(), List.of(
                new FabricBetterModelService.Adapter("missing.FabricWrappersKt", "wrap"),
                new FabricBetterModelService.Adapter(Wrapper.class.getName(), "wrap"))));
    }

    private static void load(String... ids) {
        for (String id : ids) Api.LOADED.put(id, new Renderer(id, false));
    }

    private static List<String> shown() {
        return Tracker.OPEN.stream().map(tracker -> tracker.id).toList();
    }

    private ActiveFabricMob mob(String id, String yaml) {
        return new ActiveFabricMob(entity.uuid(), definition(id, yaml), entity);
    }

    private static MobDefinition definition(String id, String yaml) {
        return MobDefinitionParser.parse(id, YamlConfig.load(yaml), warning -> {
            throw new IllegalStateException(warning);
        });
    }

    public static final class Mob implements PlatformLivingEntity {
        private final UUID uuid = UUID.randomUUID();
        private double health = 100;

        @Override public UUID uuid() { return uuid; }
        @Override public String typeKey() { return "minecraft:zombie"; }
        @Override public Position position() { return new Position("world", 0, 0, 0, 0, 0); }
        @Override public PlatformWorld world() { return null; }
        @Override public boolean isValid() { return true; }
        @Override public void teleport(Position position) {}
        @Override public Vec3 velocity() { return new Vec3(0, 0, 0); }
        @Override public void velocity(Vec3 velocity) {}
        @Override public void remove() {}
        @Override public Object handle() { return this; }
        @Override public double health() { return health; }
        @Override public void health(double health) { this.health = health; }
        @Override public double maxHealth() { return 100; }
        @Override public void maxHealth(double maxHealth) {}
        @Override public void damage(double amount, PlatformEntity source) {}
    }
}
