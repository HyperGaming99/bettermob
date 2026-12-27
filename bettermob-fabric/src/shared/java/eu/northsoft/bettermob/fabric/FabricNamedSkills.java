package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.PlatformScheduler;
import eu.northsoft.bettermob.skill.Arguments;
import eu.northsoft.bettermob.skill.Params;
import eu.northsoft.bettermob.skill.SkillDefinition;
import eu.northsoft.bettermob.skill.core.CoreSkillContext;
import eu.northsoft.bettermob.skill.core.CoreSkillEngine;
import eu.northsoft.bettermob.skill.core.CoreSkillTarget;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

final class FabricNamedSkills {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");

    private final CoreSkillEngine engine;
    private final FabricSkillRegistry registry;

    private FabricNamedSkills(CoreSkillEngine engine, FabricSkillRegistry registry) {
        this.engine = engine;
        this.registry = registry;
    }

    static void register(CoreSkillEngine engine, FabricSkillRegistry registry, PlatformScheduler scheduler) {
        FabricNamedSkills skills = new FabricNamedSkills(engine, registry);
        engine.setDelayHandler((context, ticks, continuation) -> scheduler.runLater(context.caster(), ticks, continuation));
        engine.registerMechanic("skill", (context, target, params) ->
                skills.run(params, context, target, Params.firstParam(params, "s", "skill", "skills")));
        engine.registerMechanic("randomskill", (context, target, params) -> {
            String list = Params.firstParam(params, "s", "skills", "skill");
            if (list == null) return;
            String[] ids = Params.stripQuotes(list).split(",");
            if (ids.length == 0) return;
            skills.run(Params.without(params, "s"), context, target, ids[ThreadLocalRandom.current().nextInt(ids.length)]);
        });
        engine.registerMechanic("sudoskill", (context, target, params) -> {
            if (!(target.entity() instanceof PlatformLivingEntity executor)) return;
            String id = Params.firstParam(params, "s", "skill", "skills");
            if (id == null) return;
            skills.runNamed(Params.stripQuotes(id).trim(), new CoreSkillContext(executor, context.caster(), target.position(),
                    new ConcurrentHashMap<>(), Arguments.from(params)));
        });
    }

    private void run(Map<String, String> params, CoreSkillContext context, CoreSkillTarget target, String rawId) {
        if (rawId == null) return;
        String id = Params.stripQuotes(rawId).trim();
        CoreSkillContext child = context;
        if (target.entity() instanceof PlatformLivingEntity living
                && context.caster() != null && !living.uuid().equals(context.caster().uuid())) {
            child = context.withTrigger(living);
        }
        child = child.withArguments(Arguments.from(params));
        if (id.startsWith("[")) engine.executeInline(id, child);
        else runNamed(id, child);
    }

    private void runNamed(String id, CoreSkillContext context) {
        SkillDefinition skill = registry.get(id);
        if (skill == null) {
            LOGGER.warn("Skill '{}' is not registered", id);
            return;
        }
        engine.executeSkill(skill, context);
    }
}
