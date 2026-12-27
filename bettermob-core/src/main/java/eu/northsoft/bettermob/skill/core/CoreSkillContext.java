package eu.northsoft.bettermob.skill.core;

import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.Position;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public record CoreSkillContext(
        PlatformLivingEntity caster,
        PlatformLivingEntity trigger,
        Position origin,
        Map<String, String> variables,
        Map<String, String> arguments,
        boolean targetIsTrigger
) {
    public CoreSkillContext(PlatformLivingEntity caster, PlatformLivingEntity trigger, Position origin,
                            Map<String, String> variables, Map<String, String> arguments) {
        this(caster, trigger, origin, variables, arguments, false);
    }

    public CoreSkillContext(PlatformLivingEntity caster) {
        this(caster, null, caster != null ? caster.position() : null, new ConcurrentHashMap<>(), Map.of());
    }

    public CoreSkillContext(PlatformLivingEntity caster, PlatformLivingEntity trigger) {
        this(caster, trigger, caster != null ? caster.position() : null, new ConcurrentHashMap<>(), Map.of());
    }

    public CoreSkillContext withTrigger(PlatformLivingEntity newTrigger) {
        return new CoreSkillContext(caster, newTrigger, origin, variables, arguments, true);
    }

    public CoreSkillContext withArguments(Map<String, String> newArguments) {
        return new CoreSkillContext(caster, trigger, origin, variables, newArguments, targetIsTrigger);
    }
}
