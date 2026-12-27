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
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ActiveFabricMobTest {
    private static final FabricModels MODELS = new FabricModels(new FabricBetterModelService(), message -> { });

    private static class MockLivingEntity implements PlatformLivingEntity {
        private final UUID uuid = UUID.randomUUID();
        private double health = 100.0;
        private double maxHealth = 100.0;
        private String customName = "Original";
        private boolean customNameVisible = false;

        @Override public UUID uuid() { return uuid; }
        @Override public String typeKey() { return "minecraft:zombie"; }
        @Override public Position position() { return new Position("minecraft:overworld", 0, 64, 0, 0, 0); }
        @Override public PlatformWorld world() { return null; }
        @Override public boolean isValid() { return true; }
        @Override public void teleport(Position position) {}
        @Override public Vec3 velocity() { return new Vec3(0, 0, 0); }
        @Override public void velocity(Vec3 velocity) {}
        @Override public void remove() {}
        @Override public Object handle() { return this; }
        @Override public String customName() { return customName; }
        @Override public void customName(String name) { this.customName = name; }
        @Override public boolean isCustomNameVisible() { return customNameVisible; }
        @Override public void customNameVisible(boolean visible) { this.customNameVisible = visible; }
        @Override public double health() { return health; }
        @Override public void health(double health) { this.health = health; }
        @Override public double maxHealth() { return maxHealth; }
        @Override public void maxHealth(double maxHealth) { this.maxHealth = maxHealth; }
        @Override public void damage(double amount, PlatformEntity source) { this.health -= amount; }
    }

    @Test
    void transitionsPhaseOnHealthThreshold() {
        String yaml = """
                Type: ZOMBIE
                Display: 'Phase 0 Boss'
                Health: 100
                Phases:
                  - Health: '<50%'
                    Display: 'Phase 1 Enraged'
                    OnStart:
                      - test_step{} @self
                """;

        MobDefinition def = MobDefinitionParser.parse("boss", YamlConfig.load(yaml), err -> {});
        assertNotNull(def);
        assertEquals(1, def.phases.size());

        MockLivingEntity entity = new MockLivingEntity();
        ActiveFabricMob mob = new ActiveFabricMob(entity.uuid(), def, entity);
        CoreSkillEngine engine = new CoreSkillEngine();
        List<String> executed = new ArrayList<>();
        engine.registerMechanic("test_step", (ctx, target, params) -> executed.add("started"));

        mob.checkPhases(engine, MODELS);
        assertEquals(-1, mob.currentPhaseIndex());
        assertEquals(0, executed.size());

        entity.health(40.0);
        mob.checkPhases(engine, MODELS);

        assertEquals(0, mob.currentPhaseIndex());
        assertEquals("Phase 1 Enraged", entity.customName());
        assertEquals(1, executed.size());
    }

    @Test
    void phaseReplacesTriggersAndHealingBackRunsNoStartSkills() {
        String yaml = """
                Type: ZOMBIE
                Display: 'Base'
                Health: 100
                Skills:
                  - test_step{s=base} ~onDamaged
                Phases:
                  - Health: '<70%'
                    Display: 'First'
                    Skills:
                      - test_step{s=first} ~onPhase
                      - test_step{s=hurt} ~onDamaged
                  - Health: '<30%'
                    OnStart:
                      - test_step{s=second}
                """;
        MobDefinition def = MobDefinitionParser.parse("boss", YamlConfig.load(yaml), err -> {});
        MockLivingEntity entity = new MockLivingEntity();
        ActiveFabricMob mob = new ActiveFabricMob(entity.uuid(), def, entity);
        CoreSkillEngine engine = new CoreSkillEngine();
        List<String> executed = new ArrayList<>();
        engine.registerMechanic("test_step", (ctx, target, params) -> executed.add(params.get("s")));
        var damaged = MobDefinition.SkillTrigger.Trigger.DAMAGED;

        assertEquals(def.triggersOf(damaged), mob.triggersOf(damaged));

        entity.health(60);
        mob.checkPhases(engine, MODELS);
        assertEquals("First", entity.customName());
        assertEquals(def.phases.get(0).triggersOf(damaged), mob.triggersOf(damaged));

        entity.health(20);
        mob.checkPhases(engine, MODELS);
        assertEquals("Base", entity.customName());
        assertEquals(List.of(), mob.triggersOf(damaged));

        entity.health(60);
        mob.checkPhases(engine, MODELS);
        entity.health(100);
        mob.checkPhases(engine, MODELS);
        assertEquals(-1, mob.currentPhaseIndex());
        assertEquals("Base", entity.customName());
        assertEquals(def.triggersOf(damaged), mob.triggersOf(damaged));
        assertEquals(List.of("first", "second"), executed);
    }

    @Test
    void reloadShowsTheNewPhaseWithoutStartSkills() {
        MobDefinition plain = MobDefinitionParser.parse("boss", YamlConfig.load("Type: ZOMBIE\nDisplay: 'Base'\n"), err -> {});
        MobDefinition phased = MobDefinitionParser.parse("boss", YamlConfig.load("""
                Type: ZOMBIE
                Display: 'Base'
                Phases:
                  - Health: '<50%'
                    Display: 'Angry'
                    OnStart:
                      - test_step
                """), err -> {});
        MockLivingEntity entity = new MockLivingEntity();
        entity.health(40);
        ActiveFabricMob mob = new ActiveFabricMob(entity.uuid(), plain, entity);

        mob.updateDefinition(phased, MODELS);
        assertEquals("Angry", entity.customName());
        assertEquals(0, mob.currentPhaseIndex());

        mob.updateDefinition(plain, MODELS);
        assertEquals("Base", entity.customName());
        assertEquals(-1, mob.currentPhaseIndex());
    }

    @Test
    void startSkillThatReachesTheNextPhaseKeepsPhaseTriggersApart() {
        String yaml = """
                Type: ZOMBIE
                Health: 100
                Phases:
                  - Health: '<70%'
                    OnStart:
                      - hurt_self
                    Skills:
                      - test_step{s=first} ~onPhase
                  - Health: '<30%'
                    Skills:
                      - test_step{s=second} ~onPhase
                """;
        MobDefinition def = MobDefinitionParser.parse("boss", YamlConfig.load(yaml), err -> {});
        MockLivingEntity entity = new MockLivingEntity();
        ActiveFabricMob mob = new ActiveFabricMob(entity.uuid(), def, entity);
        CoreSkillEngine engine = new CoreSkillEngine();
        List<String> executed = new ArrayList<>();
        engine.registerMechanic("test_step", (ctx, target, params) -> executed.add(params.get("s")));
        engine.registerMechanic("hurt_self", (ctx, target, params) -> {
            entity.health(10);
            mob.checkPhases(engine, MODELS);
        });

        entity.health(60);
        mob.checkPhases(engine, MODELS);
        assertEquals(List.of("second", "first"), executed);
        assertEquals(1, mob.currentPhaseIndex());
    }

    @Test
    void firesHealthTriggerOnlyWhenCrossingThreshold() {
        String yaml = """
                Type: ZOMBIE
                Health: 100
                Skills:
                  - test_step{} @self ~onHealth<50%
                """;
        MobDefinition def = MobDefinitionParser.parse("threshold_mob", YamlConfig.load(yaml), err -> {});
        assertNotNull(def);
        assertEquals(1, def.triggersOf(MobDefinition.SkillTrigger.Trigger.HEALTH).size());

        MockLivingEntity entity = new MockLivingEntity();
        ActiveFabricMob mob = new ActiveFabricMob(entity.uuid(), def, entity);

        assertEquals(0, mob.crossedHealthTriggers(60, 100).size());
        assertEquals(1, mob.crossedHealthTriggers(45, 100).size());
        assertEquals(0, mob.crossedHealthTriggers(40, 100).size());
        assertEquals(0, mob.crossedHealthTriggers(35, 100).size());
        assertEquals(0, mob.crossedHealthTriggers(80, 100).size());
        assertEquals(1, mob.crossedHealthTriggers(30, 100).size());
        assertEquals(0, mob.crossedHealthTriggers(0, 100).size());
    }

    @Test
    void tickRefreshesHealthBaseline() {
        String yaml = """
                Type: ZOMBIE
                Health: 100
                Skills:
                  - test_step{} @self ~onHealth<50%
                """;
        MobDefinition def = MobDefinitionParser.parse("baseline_mob", YamlConfig.load(yaml), err -> {});
        assertNotNull(def);

        MockLivingEntity entity = new MockLivingEntity();
        ActiveFabricMob mob = new ActiveFabricMob(entity.uuid(), def, entity);

        entity.health(20.0);
        mob.tick();
        assertEquals(0, mob.crossedHealthTriggers(10, 100).size());

        entity.health(90.0);
        mob.tick();
        assertEquals(1, mob.crossedHealthTriggers(10, 100).size());
    }

    @Test
    void managesActiveMobsLifecycle() {
        BetterMobFabricMod mod = new BetterMobFabricMod();
        CoreSkillEngine engine = new CoreSkillEngine();
        FabricMobManager manager = new FabricMobManager(mod, engine, MODELS);

        String yaml = "Type: ZOMBIE\nHealth: 50\n";
        MobDefinition def = MobDefinitionParser.parse("simple_mob", YamlConfig.load(yaml), err -> {});

        MockLivingEntity entity = new MockLivingEntity();
        manager.register(entity.uuid(), def, entity);

        assertNotNull(manager.get(entity.uuid()));
        assertEquals("simple_mob", manager.get(entity.uuid()).definition().id);

        manager.unregister(entity.uuid());
        assertNull(manager.get(entity.uuid()));
    }

    @Test
    void executesHealTrigger() {
        String yaml = """
                Type: ZOMBIE
                Display: 'Heal Mob'
                Health: 100
                Skills:
                  - test_heal @self ~onHeal
                """;
        MobDefinition def = MobDefinitionParser.parse("heal_mob", YamlConfig.load(yaml), err -> {});
        assertNotNull(def);
        assertEquals(1, def.triggersOf(MobDefinition.SkillTrigger.Trigger.HEAL).size());

        List<String> executed = new ArrayList<>();
        CoreSkillEngine engine = new CoreSkillEngine();
        engine.registerMechanic("test_heal", (ctx, target, params) -> executed.add("healed"));

        FabricMobManager manager = new FabricMobManager(null, engine, MODELS);
        MockLivingEntity entity = new MockLivingEntity();
        manager.register(entity.uuid(), def, entity);

        ActiveFabricMob mob = manager.get(entity.uuid());
        assertNotNull(mob);

        manager.onHeal(null, 0.0f);
        assertEquals(List.of(), executed);

        var ctx = new eu.northsoft.bettermob.skill.core.CoreSkillContext(mob.entity(), null);
        for (var trigger : mob.definition().triggersOf(MobDefinition.SkillTrigger.Trigger.HEAL)) {
            engine.executeStep(trigger.step(), ctx);
        }

        assertEquals(List.of("healed"), executed);
    }
}
