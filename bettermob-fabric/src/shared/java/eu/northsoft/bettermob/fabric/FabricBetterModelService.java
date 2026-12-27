package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.ModelService;
import eu.northsoft.bettermob.platform.PlatformEntity;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public final class FabricBetterModelService implements ModelService {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");
    private static final Names BETTER_MODEL = new Names("kr.toxicity.model.api.BetterModel", List.of(
            new Adapter("kr.toxicity.model.impl.fabric.FabricWrappersKt", "wrap"),
            new Adapter("kr.toxicity.model.api.fabric.platform.FabricAdapter", "adapt")));

    record Adapter(String className, String method) {}

    record Names(String api, List<Adapter> adapters) {}

    private record Api(Method modelOrNull, List<Method> adapters, String problem) {}

    private final Supplier<Optional<String>> installedVersion;
    private final Names names;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();
    private volatile Api api;

    public FabricBetterModelService() {
        this(() -> FabricLoader.getInstance().getModContainer("bettermodel")
                .map(container -> container.getMetadata().getVersion().getFriendlyString()), BETTER_MODEL);
    }

    FabricBetterModelService(Supplier<Optional<String>> installedVersion, Names names) {
        this.installedVersion = installedVersion;
        this.names = names;
    }

    @Override
    public String id() {
        return "bettermodel";
    }

    @Override
    public boolean available() {
        return problem() == null;
    }

    @Override
    public String problem() {
        return api().problem();
    }

    private Api api() {
        Api known = api;
        if (known == null) api = known = resolve();
        return known;
    }

    private Api resolve() {
        String version = installedVersion.get().orElse(null);
        if (version == null) return new Api(null, List.of(), "BetterModel is not installed. Mobs appear without a model");
        try {
            Method modelOrNull = Class.forName(names.api()).getMethod("modelOrNull", String.class);
            for (Adapter adapter : names.adapters()) {
                List<Method> found = staticMethods(adapter);
                if (!found.isEmpty()) return new Api(modelOrNull, found, null);
            }
            return incompatible(version, "no way to pass an entity to it was found");
        } catch (ReflectiveOperationException | LinkageError exception) {
            return incompatible(version, exception.toString());
        }
    }

    private static Api incompatible(String version, String reason) {
        return new Api(null, List.of(), "BetterModel " + version + " does not fit this version of BetterMob (" + reason
                + "). Mobs appear without a model");
    }

    private static List<Method> staticMethods(Adapter adapter) {
        try {
            return Arrays.stream(Class.forName(adapter.className()).getMethods())
                    .filter(method -> method.getName().equals(adapter.method()) && method.getParameterCount() == 1
                            && Modifier.isStatic(method.getModifiers()))
                    .toList();
        } catch (ClassNotFoundException | LinkageError exception) {
            return List.of();
        }
    }

    @Override
    public boolean hasModel(String modelId) {
        return renderer(modelId) != null;
    }

    private Object renderer(String modelId) {
        if (modelId == null || !available()) return null;
        try {
            return api().modelOrNull().invoke(null, modelId);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError notLoadedYet) {
            return null;
        }
    }

    @Override
    public Object attach(PlatformEntity entity, String modelId) {
        Object renderer = entity == null ? null : renderer(modelId);
        if (renderer == null) return null;
        try {
            Object adapted = invokeMostGeneral(api().adapters(), null, entity.handle());
            List<Method> create = Arrays.stream(renderer.getClass().getMethods())
                    .filter(method -> method.getName().equals("getOrCreate") && method.getParameterCount() == 1)
                    .toList();
            return invokeMostGeneral(create, renderer, adapted);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            report("show the model '" + modelId + "'", exception);
            return null;
        }
    }

    private static Object invokeMostGeneral(List<Method> methods, Object owner, Object argument) throws ReflectiveOperationException {
        Method method = methods.stream()
                .filter(candidate -> candidate.getParameterTypes()[0].isInstance(argument))
                .reduce((first, second) -> first.getParameterTypes()[0].isAssignableFrom(second.getParameterTypes()[0]) ? first : second)
                .orElseThrow(() -> new NoSuchMethodException("nothing accepts " + (argument == null ? null : argument.getClass().getName())));
        return method.invoke(owner, argument);
    }

    @Override
    public boolean isShown(Object model) {
        return !Boolean.TRUE.equals(call(model, "check a model", "isClosed"));
    }

    @Override
    public boolean play(Object model, String animation, Map<String, String> params) {
        return animation != null && Boolean.TRUE.equals(call(model, "play '" + animation + "'", "animate", animation));
    }

    @Override
    public boolean tint(Object model, String part, boolean exact, int rgb) {
        return false;
    }

    @Override
    public boolean partVisible(Object model, String part, boolean exact, boolean visible) {
        return false;
    }

    @Override
    public void detach(Object model) {
        call(model, "remove a model", "close");
    }

    private Object call(Object model, String action, String method, Object... arguments) {
        if (model == null) return null;
        try {
            Class<?>[] types = Arrays.stream(arguments).map(Object::getClass).toArray(Class<?>[]::new);
            return model.getClass().getMethod(method, types).invoke(model, arguments);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError exception) {
            report(action, exception);
            return null;
        }
    }

    private void report(String action, Throwable exception) {
        Throwable cause = exception instanceof InvocationTargetException && exception.getCause() != null ? exception.getCause() : exception;
        if (reported.add(action + cause.getClass().getName())) LOGGER.warn("BetterModel could not {}", action, cause);
    }
}
