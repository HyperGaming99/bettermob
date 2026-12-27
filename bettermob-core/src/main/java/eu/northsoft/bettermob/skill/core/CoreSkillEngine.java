package eu.northsoft.bettermob.skill.core;

import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.platform.Vec3;
import eu.northsoft.bettermob.skill.Arguments;
import eu.northsoft.bettermob.skill.Condition;
import eu.northsoft.bettermob.skill.InlineSkills;
import eu.northsoft.bettermob.skill.Params;
import eu.northsoft.bettermob.skill.SkillDefinition;
import eu.northsoft.bettermob.skill.SkillState;
import eu.northsoft.bettermob.skill.SkillStep;
import eu.northsoft.bettermob.skill.Substitutions;
import eu.northsoft.bettermob.skill.condition.RangeSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Platform-neutral skill execution engine for evaluating steps, conditions, targeters, and mechanics.
 */
public class CoreSkillEngine {
    private static final int ACTION_BAR_REPEAT_TICKS = 20;
    private static final int MAX_VELOCITY_REPEATS = 1200;
    private static final Map<String, String> FORMER_POTION_NAMES = Map.of(
            "slow", "slowness", "fast_digging", "haste", "slow_digging", "mining_fatigue",
            "increase_damage", "strength", "heal", "instant_health", "harm", "instant_damage",
            "jump", "jump_boost", "confusion", "nausea", "damage_resistance", "resistance");

    private final SkillState state = new SkillState();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final InlineSkills inlineSkills = new InlineSkills(line -> warnOnce("Invalid inline skill line: " + line));
    private final Map<String, CoreSkillCondition> conditions = new ConcurrentHashMap<>();
    private final Map<String, CoreSkillTargeter> targeters = new ConcurrentHashMap<>();
    private final Map<String, CoreSkillMechanic> mechanics = new ConcurrentHashMap<>();
    private Consumer<String> warningHandler = msg -> {};
    private BiConsumer<String, Throwable> errorHandler = (message, cause) -> {};
    private DelayHandler delayHandler = (context, ticks, continuation) -> {};
    private SkillCaller skillCaller = (skillId, context, target, params) -> false;
    private final ThreadLocal<Integer> skillDepth = ThreadLocal.withInitial(() -> 0);

    @FunctionalInterface
    public interface DelayHandler {
        void schedule(CoreSkillContext context, int ticks, Runnable continuation);
    }

    @FunctionalInterface
    public interface SkillCaller {
        boolean call(String skillId, CoreSkillContext context, CoreSkillTarget target, Map<String, String> params);
    }

    public CoreSkillEngine() {
        registerBuiltins();
    }

    public void setWarningHandler(Consumer<String> warningHandler) {
        this.warningHandler = warningHandler != null ? warningHandler : msg -> {};
    }

    public void setErrorHandler(BiConsumer<String, Throwable> errorHandler) {
        this.errorHandler = errorHandler != null ? errorHandler : (message, cause) -> {};
    }

    public void setDelayHandler(DelayHandler delayHandler) {
        this.delayHandler = delayHandler != null ? delayHandler : (context, ticks, continuation) -> {};
    }

    public void setSkillCaller(SkillCaller skillCaller) {
        this.skillCaller = skillCaller != null ? skillCaller : (skillId, context, target, params) -> false;
    }

    private void warnOnce(String message) {
        if (warned.add(message)) warningHandler.accept(message);
    }

    public SkillState state() {
        return state;
    }

    public void registerCondition(String name, CoreSkillCondition condition) {
        conditions.put(name.toLowerCase(Locale.ROOT), condition);
    }

    public void registerTargeter(String name, CoreSkillTargeter targeter) {
        targeters.put(name.toLowerCase(Locale.ROOT), targeter);
    }

    public void registerMechanic(String name, CoreSkillMechanic mechanic) {
        mechanics.put(name.toLowerCase(Locale.ROOT), mechanic);
    }

    private void registerBuiltins() {
        CoreSkillTargeter self = (params, ctx) -> List.of(CoreSkillTarget.ofEntity(ctx.caster()));
        for (String name : List.of("self", "caster", "mob")) registerTargeter(name, self);
        CoreSkillTargeter trigger = (params, ctx) -> List.of(CoreSkillTarget.ofEntity(ctx.trigger() != null ? ctx.trigger() : ctx.caster()));
        for (String name : List.of("target", "trigger")) registerTargeter(name, trigger);

        CoreSkillTargeter livingInRadius = (params, ctx) -> inRadius(params, ctx, false, Integer.MAX_VALUE);
        for (String name : List.of("entitiesinradius", "eir", "livingentitiesinradius", "leir")) registerTargeter(name, livingInRadius);
        registerTargeter("playersinradius", (params, ctx) -> inRadius(params, ctx, true, Integer.MAX_VALUE));
        registerTargeter("pir", (params, ctx) -> inRadius(params, ctx, true, 1));

        CoreSkillTargeter nearestPlayer = (params, ctx) -> {
            Position center = ctx.caster() != null ? ctx.caster().position() : null;
            var world = ctx.caster() != null ? ctx.caster().world() : null;
            if (center == null || world == null) return List.of();
            double radius = Params.parseNumber(Params.firstParam(params, "r", "radius", "range"), 32.0);
            return world.nearestPlayer(center, radius)
                    .map(CoreSkillTarget::ofEntity)
                    .map(List::of)
                    .orElse(List.of());
        };
        registerTargeter("nearestplayer", nearestPlayer);
        registerTargeter("p", nearestPlayer);

        registerMechanic("damage", (ctx, target, params) -> {
            if (target.entity() instanceof PlatformLivingEntity living) {
                double amount = Params.parseNumber(params.getOrDefault("amount", params.get("a")), 1.0);
                state.applyDamage(living, amount, ctx.caster());
            }
        });

        registerMechanic("heal", (ctx, target, params) -> {
            if (target.entity() instanceof PlatformLivingEntity living && !living.isDead()) {
                double amount = Params.parseNumber(params.getOrDefault("amount", params.get("a")), 1.0);
                living.health(Math.min(living.maxHealth(), living.health() + amount));
            }
        });

        CoreSkillMechanic message = (ctx, target, params) -> {
            String text = renderText(ctx, target, params);
            if (text != null) target.entity().sendMessage(text);
        };
        for (String name : List.of("message", "msg")) registerMechanic(name, message);

        CoreSkillMechanic actionBar = (ctx, target, params) -> {
            String text = renderText(ctx, target, params);
            if (text == null) return;
            target.entity().sendActionBar(text);
            int duration = Params.parseInt(Params.firstParam(params, "d", "duration"), 0);
            for (int elapsed = ACTION_BAR_REPEAT_TICKS; elapsed < duration; elapsed += ACTION_BAR_REPEAT_TICKS) {
                delayHandler.schedule(ctx, elapsed, () -> target.entity().sendActionBar(text));
            }
        };
        for (String name : List.of("actionbar", "actionmessage")) registerMechanic(name, actionBar);

        registerMechanic("gcd", (ctx, target, params) -> {
            if (ctx.caster() != null) state.setGcd(ctx.caster().uuid(), Params.parseInt(params.get("ticks"), 20));
        });

        registerMechanic("sound", (ctx, target, params) -> {
            String name = Params.firstParam(params, "s", "sound");
            if (name == null) return;
            float pitch = Params.parseFloat(params.get("p"), 1f);
            float volume = Params.parseFloat(params.get("v"), 1f);
            Position pos = target.position() != null ? target.position() : (ctx.caster() != null ? ctx.caster().position() : null);
            var world = ctx.caster() != null ? ctx.caster().world() : (target.entity() != null ? target.entity().world() : null);
            if (pos != null && world != null) {
                world.playSound(pos, name, volume, pitch);
            }
        });

        registerMechanic("velocity", (ctx, target, params) -> {
            if (target.entity() == null) return;
            String mode = params.getOrDefault("m", params.getOrDefault("mode", "SET")).trim().toUpperCase(Locale.ROOT);
            Vec3 change = new Vec3(
                    Params.parseFloat(params.get("x"), 0f),
                    Params.parseFloat(params.get("y"), 0f),
                    Params.parseFloat(params.get("z"), 0f));
            changeVelocity(target.entity(), mode, change);
            int interval = Math.max(1, Params.parseInt(Params.firstParam(params, "repeatinterval", "ri"), 1));
            int repeat = Math.min(MAX_VELOCITY_REPEATS, Params.parseInt(params.get("repeat"), 0));
            for (int i = 1; i <= repeat; i++) {
                delayHandler.schedule(ctx, i * interval, () -> changeVelocity(target.entity(), mode, change));
            }
        });

        registerMechanic("potion", (ctx, target, params) -> {
            if (target.entity() instanceof PlatformLivingEntity living) {
                String type = Params.firstParam(params, "type", "t");
                int duration = Params.parseInt(Params.firstParam(params, "duration", "d"), 20);
                int level = Params.parseInt(Params.firstParam(params, "level", "l"), 1);
                living.addPotionEffect(potionName(type == null ? "slowness" : type), duration, Math.max(0, level - 1));
            }
        });

        CoreSkillMechanic potionClear = (ctx, target, params) -> {
            if (!(target.entity() instanceof PlatformLivingEntity living)) return;
            String types = Params.firstParam(params, "type", "t", "types");
            if (types == null || types.isBlank()) {
                living.clearPotionEffects();
                return;
            }
            for (String type : Params.stripQuotes(types).split(",")) {
                living.removePotionEffect(potionName(type));
            }
        };
        for (String name : List.of("potionclear", "removepotion")) registerMechanic(name, potionClear);

        registerMechanic("ignite", (ctx, target, params) -> {
            if (target.entity() != null) {
                int ticks = Params.parseInt(Params.firstParam(params, "t", "ticks", "duration", "d"), 100);
                target.entity().setFireTicks(ticks);
            }
        });

        registerMechanic("remove", (ctx, target, params) -> {
            if (target.entity() != null) {
                target.entity().remove();
            }
        });

        registerMechanic("setname", (ctx, target, params) -> {
            if (target.entity() == null) return;
            String raw = Params.firstParam(params, "n", "name", "m");
            if (raw == null) return;
            String name = Params.stripQuotes(raw).replace('&', '\u00a7');
            target.entity().customName(name.isBlank() ? null : name);
            target.entity().customNameVisible(!name.isBlank());
        });

        registerMechanic("setgravity", (ctx, target, params) -> {
            if (target.entity() == null) return;
            target.entity().gravity(!"false".equalsIgnoreCase(Params.firstParam(params, "g", "gravity", "value")));
        });

        registerMechanic("freeze", (ctx, target, params) -> {
            if (target.entity() == null) return;
            int ticks = Params.parseInt(Params.firstParam(params, "ticks", "t", "d", "duration"), 140);
            target.entity().freezeTicks(Math.max(ticks, target.entity().freezeTicks()));
        });

        CoreSkillMechanic teleportY = (ctx, target, params) -> {
            if (target.entity() == null) return;
            Position current = target.position();
            if (current == null) return;
            double y = Params.parseNumber(Params.firstParam(params, "y"), Double.NaN);
            if (!Double.isFinite(y)) return;
            target.entity().teleport(new Position(current.world(), current.x(), y, current.z(), current.yaw(), current.pitch()));
        };
        for (String name : List.of("teleporty", "tpy")) registerMechanic(name, teleportY);

        registerMechanic("setrotation", (ctx, target, params) -> setRotation(target, params, false));
        registerMechanic("setpitch", (ctx, target, params) -> setRotation(target, params, true));

        registerMechanic("setblock", (ctx, target, params) -> {
            Position pos = target.position();
            if (pos == null) return;
            var world = target.entity() != null ? target.entity().world() : (ctx.caster() != null ? ctx.caster().world() : null);
            String block = Params.firstParam(params, "m", "material", "type", "block");
            if (world != null && world.key().equals(pos.world()) && block != null) {
                world.setBlock(pos.blockX(), pos.blockY(), pos.blockZ(), Params.stripQuotes(block));
            }
        });

        registerMechanic("breakblock", (ctx, target, params) -> {
            Position pos = target.position();
            if (pos == null) return;
            var world = target.entity() != null ? target.entity().world() : (ctx.caster() != null ? ctx.caster().world() : null);
            if (world == null || !world.key().equals(pos.world())) return;
            if ("true".equalsIgnoreCase(params.get("usetool"))) world.breakBlock(pos.blockX(), pos.blockY(), pos.blockZ());
            else world.setBlock(pos.blockX(), pos.blockY(), pos.blockZ(), "minecraft:air");
        });

        registerMechanic("teleport", (ctx, target, params) -> {
            if (ctx.caster() == null || target.entity() == null || target.entity().uuid().equals(ctx.caster().uuid())) return;
            Position destination = target.position();
            Position casterPosition = ctx.caster().position();
            if (destination == null || casterPosition == null || !destination.world().equals(casterPosition.world())) return;
            ctx.caster().teleport(destination.withRotation(casterPosition.yaw(), casterPosition.pitch()));
        });

        registerMechanic("lightning", (ctx, target, params) -> strikeLightning(ctx, target, "true".equalsIgnoreCase(params.get("damage"))));
        registerMechanic("fakelightning", (ctx, target, params) -> strikeLightning(ctx, target, false));

        registerCondition("chance", (ctx, raw, target) -> {
            float chance = Params.parseFloat(Params.conditionParam(raw, "chance", "c"), 1f);
            return ThreadLocalRandom.current().nextDouble() < chance;
        });

        registerCondition("health", (ctx, raw, target) -> {
            var entity = target != null && target.entity() instanceof PlatformLivingEntity living ? living : ctx.caster();
            if (entity == null) return false;
            String spec = Params.conditionParam(raw, "h", "health");
            if (!spec.endsWith("%")) return RangeSpec.matches(spec, entity.health());
            return entity.maxHealth() > 0
                    && RangeSpec.matches(spec.substring(0, spec.length() - 1), entity.health() / entity.maxHealth() * 100);
        });

        registerCondition("distance", (ctx, raw, target) -> {
            if (ctx.caster() == null || ctx.trigger() == null) return false;
            Position p1 = ctx.caster().position();
            Position p2 = ctx.trigger().position();
            if (p1 == null || p2 == null || !p1.world().equals(p2.world())) return false;
            return RangeSpec.matches(Params.conditionParam(raw, "d", "distance"), Math.sqrt(p1.distanceSquared(p2)));
        });

        registerCondition("offgcd", (ctx, raw, target) -> {
            return ctx.caster() == null || !state.hasActiveGcd(ctx.caster().uuid());
        });

        registerCondition("skilloncooldown", (ctx, raw, target) -> {
            if (ctx.caster() == null) return false;
            String skillId = Params.conditionParam(raw, "skill", "s", "name");
            return skillId != null && state.skillOnCooldown(ctx.caster().uuid(), skillId);
        });

        registerCondition("stringequals", (ctx, raw, target) ->
                Params.conditionParam(raw, "val1", "value1", "a").equals(Params.conditionParam(raw, "val2", "value2", "b")));
        registerCondition("stringeq", conditions.get("stringequals"));
    }

    private List<CoreSkillTarget> inRadius(Map<String, String> params, CoreSkillContext ctx, boolean playersOnly, int defaultLimit) {
        int limit = Params.parseInt(params.get("limit"), defaultLimit);
        Position center = ctx.caster() != null ? ctx.caster().position() : null;
        var world = ctx.caster() != null ? ctx.caster().world() : null;
        if (limit <= 0 || center == null || world == null) return List.of();
        double radius = Params.parseNumber(Params.firstParam(params, "r", "radius", "range"), playersOnly ? 10.0 : 5.0);
        List<String> conditions = params.containsKey("conditions") ? InlineSkills.splitInline(params.get("conditions")) : List.of();
        List<CoreSkillTarget> found = new ArrayList<>();
        for (var entity : world.nearbyEntities(center, radius)) {
            if (!(entity instanceof PlatformLivingEntity living) || !living.isValid() || living.typeKey().equals("minecraft:armor_stand")) continue;
            if (playersOnly && !living.isPlayer()) continue;
            Position at = living.position();
            if (at == null || center.distanceSquared(at) > radius * radius) continue;
            if (matchesCandidate(conditions, living, ctx)) found.add(CoreSkillTarget.ofEntity(living));
        }
        Comparator<CoreSkillTarget> byDistance = Comparator.comparingDouble(target -> center.distanceSquared(target.position()));
        switch (params.getOrDefault("sort", "nearest").toLowerCase(Locale.ROOT)) {
            case "farthest" -> found.sort(byDistance.reversed());
            case "random" -> Collections.shuffle(found);
            default -> found.sort(byDistance);
        }
        return found.size() > limit ? found.subList(0, limit) : found;
    }

    private boolean matchesCandidate(List<String> conditions, PlatformLivingEntity candidate, CoreSkillContext context) {
        for (String raw : conditions) {
            Condition condition = Condition.parse(raw);
            if (condition != null && !matchesCandidate(condition, candidate, context)) return false;
        }
        return true;
    }

    private boolean matchesCandidate(Condition condition, PlatformLivingEntity candidate, CoreSkillContext context) {
        boolean expected = condition.expected() == null || condition.expected();
        if (condition.composite()) {
            return Condition.holds(condition.params(), atom -> matchesCandidate(atom, candidate, context)) == expected;
        }
        return switch (condition.name()) {
            case "isplayer" -> candidate.isPlayer() == expected;
            case "ismob" -> candidate.isPlayer() != expected;
            case "iscaster" -> candidate.uuid().equals(context.caster().uuid()) == expected;
            default -> testCondition(condition, new CoreSkillContext(candidate, context.caster(), context.origin(),
                    context.variables(), context.arguments()), CoreSkillTarget.ofEntity(candidate));
        };
    }

    private static String renderText(CoreSkillContext ctx, CoreSkillTarget target, Map<String, String> params) {
        String raw = Params.firstParam(params, "m", "message", "msg");
        if (raw == null || target.entity() == null) return null;
        return Params.stripQuotes(raw)
                .replace("<caster.name>", ctx.caster() != null ? ctx.caster().name() : "")
                .replace("<target.name>", target.entity().name());
    }

    private static void changeVelocity(PlatformEntity entity, String mode, Vec3 change) {
        Vec3 now = entity.velocity() != null ? entity.velocity() : new Vec3(0, 0, 0);
        entity.velocity(switch (mode) {
            case "ADD" -> new Vec3(now.x() + change.x(), now.y() + change.y(), now.z() + change.z());
            case "MULTIPLY" -> new Vec3(now.x() * change.x(), now.y() * change.y(), now.z() * change.z());
            case "DIVIDE" -> new Vec3(
                    change.x() == 0 ? now.x() : now.x() / change.x(),
                    change.y() == 0 ? now.y() : now.y() / change.y(),
                    change.z() == 0 ? now.z() : now.z() / change.z());
            default -> change;
        });
    }

    private static String potionName(String raw) {
        String name = raw.trim().toLowerCase(Locale.ROOT);
        return FORMER_POTION_NAMES.getOrDefault(name, name);
    }

    private static void strikeLightning(CoreSkillContext ctx, CoreSkillTarget target, boolean damage) {
        Position pos = target.position() != null ? target.position() : (ctx.caster() != null ? ctx.caster().position() : null);
        var world = ctx.caster() != null ? ctx.caster().world() : (target.entity() != null ? target.entity().world() : null);
        if (pos != null && world != null) world.strikeLightning(pos, damage);
    }

    private static void setRotation(CoreSkillTarget target, Map<String, String> params, boolean pitchOnly) {
        if (target.entity() == null) return;
        Position current = target.position();
        if (current == null) return;
        boolean relative = "true".equalsIgnoreCase(Params.stripQuotes(params.getOrDefault("relative", "false")));
        float yaw = pitchOnly ? current.yaw() : parseRotation(Params.firstParam(params, "yaw"), current.yaw(), relative);
        String pitchParam = pitchOnly ? Params.firstParam(params, "p", "pitch") : Params.firstParam(params, "pitch");
        float pitch = parseRotation(pitchParam, current.pitch(), relative);
        target.entity().rotation(yaw, Math.max(-90f, Math.min(90f, pitch)));
    }

    private static float parseRotation(String raw, float current, boolean relative) {
        if (raw == null) return current;
        float value = Params.parseFloat(Params.stripQuotes(raw), Float.NaN);
        if (!Float.isFinite(value)) return current;
        return relative ? current + value : value;
    }

    public boolean testCondition(Condition condition, CoreSkillContext context, CoreSkillTarget target) {
        if (condition == null) return true;
        boolean expected = condition.expected() == null || condition.expected();
        if (condition.composite()) {
            return Condition.holds(condition.params(), atom -> testCondition(atom, context, target)) == expected;
        }
        CoreSkillCondition impl = conditions.get(condition.name().toLowerCase(Locale.ROOT));
        if (impl == null) {
            warnOnce("Unknown skill condition: " + condition.name());
            return true;
        }
        return impl.test(context, resolveConditionParams(condition.params(), context, target), target) == expected;
    }

    private String resolveConditionParams(String params, CoreSkillContext context, CoreSkillTarget target) {
        if (params == null || params.indexOf('<') < 0) return params;
        PlatformEntity other = target != null && target.entity() != null ? target.entity() : context.trigger();
        Map<String, String> casterVars = context.caster() != null ? state.existingVariablesOf(context.caster().uuid()) : null;
        Map<String, String> targetVars = other != null ? state.existingVariablesOf(other.uuid()) : null;
        String text = resolveArguments(params, context.arguments());
        text = Substitutions.replaceVariables(text, context.variables(), casterVars, targetVars);
        if (context.caster() != null) text = text.replace("<caster.name>", Params.stripPlaceholderValue(context.caster().name()));
        if (other != null) text = text.replace("<target.name>", Params.stripPlaceholderValue(other.name()));
        return text;
    }

    public void executeStep(SkillStep step, CoreSkillContext context) {
        if (context != null && step instanceof SkillStep.Mechanic mechanic) runMechanic(mechanic, context);
    }

    private boolean runMechanic(SkillStep.Mechanic mechanic, CoreSkillContext context) {
        if (!passesInlineCondition(mechanic, context)) return false;
        Map<String, String> params = mechanic.params();

        if (params.containsKey("delay")) {
            if (!acquireLineCooldown(mechanic, context)) return false;
            int ticks = Params.parseInt(resolveArguments(params.get("delay"), context.arguments()), 0);
            SkillStep.Mechanic later = new SkillStep.Mechanic(mechanic.name(), Params.without(Params.without(params, "delay"), "cd"),
                    mechanic.targeter(), mechanic.targeterParams(), null, false);
            delayHandler.schedule(context, Math.max(0, ticks), () -> runMechanic(later, context));
            return false;
        }
        if (mechanic.name().equals("cancelskill")) return true;

        String targeterName = !mechanic.targeter().isEmpty() ? mechanic.targeter().toLowerCase(Locale.ROOT)
                : context.targetIsTrigger() ? "trigger" : "self";
        CoreSkillTargeter targeter = targeters.get(targeterName);
        if (targeter == null) {
            warnOnce("Unknown skill targeter: @" + targeterName);
            return false;
        }
        List<CoreSkillTarget> targets = targeter.resolve(resolveArguments(mechanic.targeterParams(), context.arguments()), context);
        if (targets.isEmpty() || !acquireLineCooldown(mechanic, context)) return false;

        CoreSkillMechanic implementation = mechanics.get(mechanic.name().toLowerCase(Locale.ROOT));
        Map<String, String> casterVars = context.caster() != null ? state.existingVariablesOf(context.caster().uuid()) : null;
        Map<String, String> withArguments = resolveArguments(params, context.arguments());
        for (CoreSkillTarget target : targets) {
            Map<String, String> targetVars = target.entity() != null ? state.existingVariablesOf(target.entity().uuid()) : null;
            Map<String, String> resolved = Substitutions.resolveVariables(withArguments, context.variables(), casterVars, targetVars);
            if (implementation != null) execute(mechanic.name(), implementation, context, target, resolved);
            else if (!skillCaller.call(mechanic.name(), context, target, resolved)) warnOnce("Unknown skill mechanic: " + mechanic.name());
        }
        return false;
    }

    private void execute(String name, CoreSkillMechanic mechanic, CoreSkillContext context, CoreSkillTarget target, Map<String, String> params) {
        try {
            mechanic.execute(context, target, params);
        } catch (RuntimeException | LinkageError exception) {
            if (warned.add(name + " failed: " + exception.getClass().getName())) errorHandler.accept("Skill mechanic '" + name + "' failed", exception);
        }
    }

    private boolean passesInlineCondition(SkillStep.Mechanic mechanic, CoreSkillContext context) {
        String raw = mechanic.inlineCondition();
        if (raw == null || raw.isBlank()) return true;
        boolean onTrigger = raw.startsWith("~");
        if (onTrigger && context.trigger() == null) return false;
        Condition condition = Condition.parse(onTrigger ? raw.substring(1) : raw);
        return condition == null
                || testCondition(condition, context, onTrigger ? CoreSkillTarget.ofEntity(context.trigger()) : null) != mechanic.negated();
    }

    private boolean acquireLineCooldown(SkillStep.Mechanic mechanic, CoreSkillContext context) {
        String raw = mechanic.params().get("cd");
        if (raw == null || context.caster() == null) return true;
        float seconds = Params.parseFloat(resolveArguments(raw, context.arguments()), 0f);
        return seconds <= 0 || state.acquireStepCooldown(context.caster().uuid(), mechanic, seconds);
    }

    private Map<String, String> resolveArguments(Map<String, String> params, Map<String, String> arguments) {
        boolean needed = params.values().stream().anyMatch(value -> value.contains("<arg."));
        if (!needed) return params;
        Map<String, String> resolved = new java.util.LinkedHashMap<>();
        for (var entry : params.entrySet()) {
            resolved.put(entry.getKey(), Arguments.resolve(entry.getValue(), arguments,
                    name -> warnOnce("Missing skill argument: " + name)));
        }
        return resolved;
    }

    private String resolveArguments(String raw, Map<String, String> arguments) {
        if (raw == null || !raw.contains("<arg.")) return raw;
        return Arguments.resolve(raw, arguments, name -> warnOnce("Missing skill argument: " + name));
    }

    public void executeInline(String raw, CoreSkillContext context) {
        int depth = skillDepth.get();
        if (depth >= 32) {
            warningHandler.accept("Named or inline skill recursion limit reached");
            return;
        }
        skillDepth.set(depth + 1);
        try {
            executeSteps(inlineSkills.get(raw), 0, context);
        } finally {
            if (depth == 0) skillDepth.remove();
            else skillDepth.set(depth);
        }
    }

    public void executeSteps(List<SkillStep> steps, CoreSkillContext context) {
        executeSteps(steps, 0, context);
    }

    private void executeSteps(List<SkillStep> steps, int index, CoreSkillContext context) {
        if (steps == null || context == null) return;
        for (int i = index; i < steps.size(); i++) {
            SkillStep step = steps.get(i);
            if (step instanceof SkillStep.Delay delay) {
                int next = i + 1;
                delayHandler.schedule(context, Math.max(0, delay.ticks()), () -> executeSteps(steps, next, context));
                return;
            }
            if (step instanceof SkillStep.Mechanic mechanic && runMechanic(mechanic, context)) return;
        }
    }

    public void executeSkill(SkillDefinition skill, CoreSkillContext context) {
        if (skill == null || context == null) return;

        int depth = skillDepth.get();
        if (depth >= 32) {
            warningHandler.accept("Named skill recursion limit reached at: " + skill.id);
            return;
        }
        skillDepth.set(depth + 1);
        try {
            executeSkillAtDepth(skill, context);
        } finally {
            if (depth == 0) skillDepth.remove();
            else skillDepth.set(depth);
        }
    }

    private void executeSkillAtDepth(SkillDefinition skill, CoreSkillContext source) {
        Map<String, String> arguments = Arguments.withDefaults(source.arguments(), skill.arguments);
        CoreSkillContext context = source.withArguments(arguments);

        if (!passesAll(skill.conditions, context, CoreSkillTarget.ofEntity(context.caster()))) return;
        CoreSkillTarget target = CoreSkillTarget.ofEntity(context.trigger() != null ? context.trigger() : context.caster());
        if (!passesAll(skill.targetConditions, context, target)) return;

        if (skill.cooldown > 0 && context.caster() != null) {
            if (!state.acquireSkillCooldown(context.caster().uuid(), skill)) return;
        }

        executeSteps(skill.steps, 0, context);
    }

    private boolean passesAll(List<String> conditions, CoreSkillContext context, CoreSkillTarget target) {
        for (String raw : conditions) {
            Condition condition = Condition.parse(raw);
            if (condition == null) continue;
            boolean met = testCondition(condition, context, target);
            if ("castinstead".equals(condition.action())) {
                if (!met) continue;
                if (condition.actionValue() != null
                        && !skillCaller.call(condition.actionValue(), context, CoreSkillTarget.ofEntity(context.caster()), context.arguments())) {
                    warnOnce("Skill '" + condition.actionValue() + "' is not registered");
                }
                return false;
            }
            if (!met) return false;
        }
        return true;
    }
}
