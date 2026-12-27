package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.PlatformEntity;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class FabricModels {
    static final int REFRESH_TICKS = 100;

    private final FabricBetterModelService service;
    private final Consumer<String> warn;
    private final Set<String> explained = ConcurrentHashMap.newKeySet();

    FabricModels(FabricBetterModelService service, Consumer<String> warn) {
        this.service = service;
        this.warn = warn;
    }

    Object attach(PlatformEntity entity, String modelId) {
        Object model = service.attach(entity, modelId);
        if (model != null) FabricAdapters.hide(entity, true);
        return model;
    }

    void keepOnly(PlatformEntity entity, Object model) {
        service.detachOthers(entity, model);
    }

    void remove(PlatformEntity entity, Object model) {
        FabricAdapters.hide(entity, false);
        if (service.isShown(model)) service.detach(model);
    }

    boolean isShown(Object model) {
        return service.isShown(model);
    }

    void explain(String modelId, boolean wanted) {
        String reason = service.problem();
        if (reason == null) reason = wanted ? service.reasonForMissing(modelId) : null;
        else if (!wanted && !service.installed()) reason = null;
        if (reason != null && explained.add(reason)) warn.accept(reason);
    }

    void show(PlatformEntity entity, String modelId, ActiveFabricMob mob) {
        if (mob != null) mob.showModel(modelId, this);
        else if (attach(entity, modelId) == null) explain(modelId, true);
    }
}
