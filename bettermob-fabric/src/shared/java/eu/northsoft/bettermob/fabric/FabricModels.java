package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.ModelService;
import eu.northsoft.bettermob.platform.PlatformEntity;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class FabricModels {
    static final int REFRESH_TICKS = 100;

    private final ModelService service;
    private final Consumer<String> warn;
    private final Set<String> explained = ConcurrentHashMap.newKeySet();

    FabricModels(ModelService service, Consumer<String> warn) {
        this.service = service;
        this.warn = warn;
    }

    Object attach(PlatformEntity entity, String modelId) {
        Object model = service.attach(entity, modelId);
        if (model != null) FabricAdapters.hide(entity, true);
        return model;
    }

    void detach(PlatformEntity entity, Object model, boolean replaced) {
        if (!replaced) FabricAdapters.hide(entity, false);
        if (service.isShown(model)) service.detach(model);
    }

    boolean isShown(Object model) {
        return service.isShown(model);
    }

    void explain(String modelId) {
        String problem = service.problem();
        if (problem == null) problem = service.hasModel(modelId) ? null : "BetterModel has no model '" + modelId + "' or has not loaded it yet. The mob appears without it until then";
        if (problem != null && explained.add(problem)) warn.accept(problem);
    }

    void show(PlatformEntity entity, String modelId, ActiveFabricMob mob) {
        if (mob != null) mob.showModel(modelId, this);
        else if (attach(entity, modelId) == null) explain(modelId);
    }
}
