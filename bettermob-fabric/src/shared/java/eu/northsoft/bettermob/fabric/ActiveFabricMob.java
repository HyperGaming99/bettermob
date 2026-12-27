package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.mob.MobDefinition;
import eu.northsoft.bettermob.mob.MobPhase;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.skill.SkillState;
import eu.northsoft.bettermob.skill.core.CoreSkillContext;
import eu.northsoft.bettermob.skill.core.CoreSkillEngine;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ActiveFabricMob {
    private final UUID uuid;
    private volatile MobDefinition definition;
    private final PlatformLivingEntity entity;
    private final SkillState skillState = new SkillState();
    private int ticksAlive;
    private int currentPhaseIndex = -1;
    private double lastHealth;
    private String modelId;
    private Object model;

    public ActiveFabricMob(UUID uuid, MobDefinition definition, PlatformLivingEntity entity) {
        this.uuid = uuid;
        this.definition = definition;
        this.entity = entity;
        this.lastHealth = entity != null ? entity.health() : 0;
    }

    public UUID uuid() {
        return uuid;
    }

    public MobDefinition definition() {
        return definition;
    }

    public void updateDefinition(MobDefinition newDefinition, FabricModels models) {
        if (newDefinition == null) return;
        boolean wasInPhase = currentPhase() != null;
        boolean newModel = newDefinition.modelId != null && !newDefinition.modelId.equals(definition.modelId);
        this.definition = newDefinition;
        this.currentPhaseIndex = selectPhase();
        if (entity == null) return;
        if (newModel) showModel(newDefinition.modelId, models);
        if (wasInPhase || currentPhase() != null) applyPhaseLook(models);
    }

    public PlatformLivingEntity entity() {
        return entity;
    }

    public SkillState skillState() {
        return skillState;
    }

    public int ticksAlive() {
        return ticksAlive;
    }

    public void tick() {
        ticksAlive++;
        if (entity != null) lastHealth = entity.health();
    }

    public List<MobDefinition.SkillTrigger> crossedHealthTriggers(double health, double maxHealth) {
        double before = lastHealth;
        lastHealth = health;
        if (health <= 0) return List.of();
        List<MobDefinition.SkillTrigger> crossed = new ArrayList<>();
        for (var trigger : triggersOf(MobDefinition.SkillTrigger.Trigger.HEALTH)) {
            if (trigger.health() != null && trigger.health().matches(health, maxHealth) && !trigger.health().matches(before, maxHealth)) {
                crossed.add(trigger);
            }
        }
        return crossed;
    }

    public int currentPhaseIndex() {
        return currentPhaseIndex;
    }

    public List<MobDefinition.SkillTrigger> triggersOf(MobDefinition.SkillTrigger.Trigger type) {
        MobPhase phase = currentPhase();
        return phase == null ? definition.triggersOf(type) : phase.triggersOf(type);
    }

    private MobPhase currentPhase() {
        return currentPhaseIndex < 0 || currentPhaseIndex >= definition.phases.size() ? null : definition.phases.get(currentPhaseIndex);
    }

    private int selectPhase() {
        return !definition.hasPhases() || entity == null ? -1 : MobPhase.select(definition.phases, entity.health(), entity.maxHealth());
    }

    public void restorePhase(FabricModels models) {
        if (!definition.hasPhases() || entity == null || !entity.isValid()) return;
        currentPhaseIndex = selectPhase();
        if (currentPhase() != null) applyPhaseLook(models);
    }

    public void checkPhases(CoreSkillEngine engine, FabricModels models) {
        if (!definition.hasPhases() || entity == null || !entity.isValid()) return;
        int previous = currentPhaseIndex;
        currentPhaseIndex = selectPhase();
        if (currentPhaseIndex == previous) return;
        applyPhaseLook(models);
        if (currentPhaseIndex < previous) return;
        MobPhase entered = currentPhase();
        CoreSkillContext context = new CoreSkillContext(entity);
        for (var step : entered.start()) engine.executeStep(step, context);
        for (var trigger : entered.triggersOf(MobDefinition.SkillTrigger.Trigger.PHASE)) engine.executeStep(trigger.step(), context);
    }

    private void applyPhaseLook(FabricModels models) {
        MobPhase phase = currentPhase();
        String display = phase != null && phase.display() != null ? phase.display() : definition.displayName;
        if (display != null && !display.isBlank()) {
            entity.customName(display.replace('&', '§'));
            entity.customNameVisible(true);
        }
        boolean modelChanges = definition.phases.stream().anyMatch(value -> value.model() != null);
        String model = phase != null && phase.model() != null ? phase.model() : definition.modelId;
        if (modelChanges) showModel(model, models);
    }

    void showModel(String wanted, FabricModels models) {
        if (wanted == null || (wanted.equals(modelId) && model != null)) return;
        modelId = wanted;
        renewModel(models);
    }

    void refreshModel(FabricModels models) {
        if (modelId == null) return;
        if (model != null && models.isShown(model)) {
            models.keepOnly(entity, model);
            return;
        }
        renewModel(models);
        if (model == null) models.explain(modelId, wantsModel());
    }

    private void renewModel(FabricModels models) {
        Object previous = model;
        model = models.attach(entity, modelId);
        if (model != null || wantsModel()) models.keepOnly(entity, model);
        if (previous != null && model == null) models.remove(entity, previous);
    }

    private boolean wantsModel() {
        return !modelId.equalsIgnoreCase(definition.id);
    }
}
