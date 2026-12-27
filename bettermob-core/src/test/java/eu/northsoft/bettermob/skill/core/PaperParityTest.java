package eu.northsoft.bettermob.skill.core;

import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.PlatformWorld;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.platform.Vec3;
import eu.northsoft.bettermob.skill.SkillDefinition;
import eu.northsoft.bettermob.skill.SkillStep;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaperParityTest {
    private final Arena arena = new Arena();
    private final Fighter mob = new Fighter("Boss", false, 100, 0);
    private final Fighter near = new Fighter("Alice", true, 10, 3);
    private final Fighter middle = new Fighter("Bob", true, 90, 6);
    private final Fighter far = new Fighter("Carl", true, 90, 9);
    private final CoreSkillEngine engine = new CoreSkillEngine();
    private final CoreSkillContext context = new CoreSkillContext(mob, near);
    private final List<String> log = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final List<Integer> delays = new ArrayList<>();
    private final List<Runnable> delayed = new ArrayList<>();

    @BeforeEach
    void setUp() {
        engine.setWarningHandler(warnings::add);
        engine.setDelayHandler((ctx, ticks, continuation) -> {
            delays.add(ticks);
            delayed.add(continuation);
        });
        engine.registerMechanic("hit", (ctx, target, params) -> log.add(target.entity().name()));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "?~health{h=<50%}     | true",
            "?!~health{h=<50%}    | false",
            "?health{h=<50%}      | false",
            "?~health{h=5-20}     | true",
            "?health{h=100}       | true",
            "?distance{d=0-6}     | true",
            "?distance{d=>3.5}    | false",
            "?distance{d=<=3}     | true",
            "?distance{d=3}       | true",
            "?distance{d=5}       | false"})
    void inlineConditionsTestCasterOrTrigger(String condition, boolean runs) {
        run("hit @target " + condition);
        assertEquals(runs ? List.of("Alice") : List.of(), log);
    }

    @Test
    void triggerConditionWithoutTriggerSkipsTheLine() {
        engine.executeStep(SkillStep.parse("hit ?~chance{c=1}"), new CoreSkillContext(mob));
        assertEquals(List.of(), log);
    }

    @Test
    void lineCooldownAndDelayAreRespected() {
        SkillStep step = SkillStep.parse("hit{cd=60;delay=20}");
        engine.executeStep(step, context);
        engine.executeStep(step, context);
        assertEquals(List.of(), log);
        assertEquals(List.of(20), delays);
        delayed.forEach(Runnable::run);
        assertEquals(List.of("Boss"), log);
    }

    @Test
    void lineCooldownWorksInInlineSkills() {
        engine.executeInline("[ - hit{cd=60} ]", context);
        engine.executeInline("[ - hit{cd=60} ]", context);
        assertEquals(List.of("Boss"), log);
    }

    @Test
    void cancelSkillStopsTheRemainingLines() {
        engine.executeSteps(steps("hit", "cancelskill ?chance{c=0}", "hit", "cancelskill", "hit"), context);
        assertEquals(List.of("Boss", "Boss"), log);
        assertEquals(List.of(), warnings);
    }

    @Test
    void castInsteadReplacesTheSkillOnlyWhenTheConditionHolds() {
        List<String> called = new ArrayList<>();
        engine.setSkillCaller((id, ctx, target, params) -> called.add(id));
        engine.executeSkill(skill("chance{c=0} castinstead other"), context);
        assertEquals(List.of("Boss"), log);
        engine.executeSkill(skill("chance{c=1} castinstead other"), context);
        assertEquals(List.of("Boss"), log);
        assertEquals(List.of("other"), called);
    }

    @Test
    void distanceInSkillConditionsMeasuresToTheTrigger() {
        engine.executeSkill(skill("distance{d=<2}"), context);
        assertEquals(List.of(), log);
        engine.executeSkill(skill("distance{d=<4}"), context);
        assertEquals(List.of("Boss"), log);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "@mob                                                     | Boss",
            "@PIR                                                     | Alice",
            "@PIR{sort=farthest}                                      | Carl",
            "@PlayersInRadius                                         | Alice,Bob,Carl",
            "@PlayersInRadius{r=7}                                    | Alice,Bob",
            "@EIR{r=4}                                                | Boss,Alice",
            "@LEIR{r=4;conditions=[ - isPlayer{} true ]}              | Alice",
            "@EIR{r=20;conditions=[ - isCaster{} false - health{h=>50%} ]} | Bob,Carl",
            "@EIR{r=20;conditions=[ - distance{d=5-7} ]}              | Bob"})
    void targetersSelectTheSameEntitiesAsOnPaper(String targeter, String expected) {
        run("hit " + targeter);
        assertEquals(Arrays.asList(expected.split(",")), log);
    }

    @Test
    void targetersFallBackAndInheritLikePaper() {
        engine.executeStep(SkillStep.parse("hit @trigger"), new CoreSkillContext(mob));
        engine.executeStep(SkillStep.parse("hit"), new CoreSkillContext(mob).withTrigger(near));
        run("hit");
        assertEquals(List.of("Boss", "Alice", "Boss"), log);
    }

    @Test
    void argumentsReachTargetersAndInlineConditions() {
        CoreSkillContext withArguments = context.withArguments(Map.of("range", "4", "limit", "<50%"));
        engine.executeStep(SkillStep.parse("hit @PlayersInRadius{r=<arg.range>} ?~health{h=<arg.limit>}"), withArguments);
        assertEquals(List.of("Alice"), log);
    }

    @Test
    void unknownNamesAreLoggedOnce() {
        for (int i = 0; i < 3; i++) run("missing @self", "hit @missing", "hit ?missing");
        assertEquals(3, warnings.size());
        assertEquals(List.of("Boss", "Boss", "Boss"), log);
    }

    @Test
    void textUsesPlayerNamesAndActionBarsRepeat() {
        run("message{m=\"<caster.name> hits <target.name>\"} @target", "actionmessage{m=hi;d=50} @target");
        delayed.forEach(Runnable::run);
        assertEquals(List.of("Boss hits Alice", "bar hi", "bar hi", "bar hi"), near.received);
        assertEquals(List.of(20, 40), delays);
    }

    @Test
    void velocityRepeats() {
        run("velocity{m=ADD;y=1;repeat=2;repeatInterval=5} @target");
        delayed.forEach(Runnable::run);
        assertEquals(List.of(5, 10), delays);
        assertEquals(3.0, near.velocity().y());
    }

    @Test
    void formerPotionNamesAreTranslated() {
        run("potion{type=SLOW} @target", "potion @target", "potion{type=speed} @target", "removepotion{type=JUMP,speed} @target");
        assertEquals(List.of("+slowness", "+slowness", "+speed", "-jump_boost", "-speed"), near.received);
    }

    @Test
    void gcdBlocksOffGcd() {
        run("hit ?offgcd", "gcd{ticks=200}", "hit ?offgcd");
        assertEquals(List.of("Boss"), log);
    }

    @Test
    void failingMechanicIsReportedOnceAndDoesNotStopTheSkill() {
        List<String> errors = new ArrayList<>();
        engine.setErrorHandler((message, cause) -> errors.add(message + " " + cause.getMessage()));
        engine.registerMechanic("broken", (ctx, target, params) -> {
            throw new IllegalStateException("boom " + log.size());
        });
        engine.executeSteps(steps("broken", "hit", "broken", "hit"), context);
        assertEquals(List.of("Boss", "Boss"), log);
        assertEquals(List.of("Skill mechanic 'broken' failed boom 0"), errors);
    }

    @Test
    void skillDamageIsMarked() {
        run("damage{a=4} @target");
        assertEquals(List.of("damaged by skill: true"), near.received);
    }

    private void run(String... lines) {
        for (SkillStep step : steps(lines)) engine.executeStep(step, context);
    }

    private static List<SkillStep> steps(String... lines) {
        return Arrays.stream(lines).map(SkillStep::parse).toList();
    }

    private static SkillDefinition skill(String condition) {
        return new SkillDefinition("tested", List.of(condition), List.of(), steps("hit"), 0, Map.of());
    }

    private final class Fighter implements PlatformLivingEntity {
        private final UUID uuid = UUID.randomUUID();
        private final List<String> received = new ArrayList<>();
        private final String name;
        private final boolean player;
        private final double health;
        private final Position position;
        private Vec3 velocity = new Vec3(0, 0, 0);

        private Fighter(String name, boolean player, double health, double x) {
            this.name = name;
            this.player = player;
            this.health = health;
            this.position = new Position("world", x, 64, 0, 0, 0);
            arena.entities.add(this);
        }

        @Override public UUID uuid() { return uuid; }
        @Override public String typeKey() { return player ? "minecraft:player" : "minecraft:zombie"; }
        @Override public String name() { return name; }
        @Override public Position position() { return position; }
        @Override public PlatformWorld world() { return arena; }
        @Override public boolean isValid() { return true; }
        @Override public boolean isPlayer() { return player; }
        @Override public void teleport(Position position) {}
        @Override public Vec3 velocity() { return velocity; }
        @Override public void velocity(Vec3 velocity) { this.velocity = velocity; }
        @Override public void remove() {}
        @Override public Object handle() { return this; }
        @Override public double health() { return health; }
        @Override public void health(double health) {}
        @Override public double maxHealth() { return 100; }
        @Override public void maxHealth(double maxHealth) {}
        @Override public void damage(double amount, PlatformEntity source) { received.add("damaged by skill: " + engine.state().isApplyingDamage()); }
        @Override public void sendMessage(String message) { received.add(message); }
        @Override public void sendActionBar(String message) { received.add("bar " + message); }
        @Override public void addPotionEffect(String type, int durationTicks, int amplifier) { received.add("+" + type); }
        @Override public void removePotionEffect(String type) { received.add("-" + type); }
    }

    private static final class Arena implements PlatformWorld {
        private final List<PlatformEntity> entities = new ArrayList<>();

        @Override public String key() { return "world"; }
        @Override public long time() { return 0; }
        @Override public Optional<PlatformEntity> spawn(String typeKey, Position position) { return Optional.empty(); }
        @Override public Optional<PlatformEntity> entity(UUID uuid) { return Optional.empty(); }
        @Override public Collection<PlatformEntity> nearbyEntities(Position center, double radius) { return entities; }
        @Override public String blockKey(int x, int y, int z) { return "minecraft:air"; }
        @Override public Object handle() { return this; }
    }
}
