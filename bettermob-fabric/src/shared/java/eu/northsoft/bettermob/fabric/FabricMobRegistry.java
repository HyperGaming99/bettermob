package eu.northsoft.bettermob.fabric;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import eu.northsoft.bettermob.mob.MobDefinition;
import eu.northsoft.bettermob.mob.MobDefinitionParser;
import eu.northsoft.bettermob.platform.ConfigSection;
import eu.northsoft.bettermob.util.ReloadError;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Manages loading and caching of MobDefinitions from flat folders and packs.
 */
public final class FabricMobRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");

    private final FabricPackScanner packScanner;
    private final Path mobsDir;
    private volatile FabricDefinitions<MobDefinition> active = FabricDefinitions.empty();

    public Map<String, String> fingerprints() {
        return active.fingerprints();
    }

    public FabricMobRegistry() {
        this(resolveDefaultDataDir());
    }

    private static Path resolveDefaultDataDir() {
        try {
            if (FabricLoader.getInstance() != null) {
                Path configDir = FabricLoader.getInstance().getConfigDir();
                if (configDir != null) {
                    return configDir.resolve("bettermob");
                }
            }
        } catch (Throwable ignored) {}
        return Path.of("config/bettermob");
    }

    public FabricMobRegistry(FabricPackScanner packScanner) {
        this.packScanner = packScanner;
        this.mobsDir = packScanner.dataFolder().resolve("mobs");
    }

    public FabricMobRegistry(Path path) {
        if (path.getFileName() != null && path.getFileName().toString().equalsIgnoreCase("mobs")) {
            this.mobsDir = path;
            this.packScanner = new FabricPackScanner(path.getParent() != null ? path.getParent() : path);
        } else {
            this.mobsDir = path.resolve("mobs");
            this.packScanner = new FabricPackScanner(path);
        }
    }

    public void load() {
        ensureDefaultTemplates();
        apply(read(error -> LOGGER.error("Failed to load {}", error)));
    }

    FabricDefinitions<MobDefinition> read(Consumer<ReloadError> errors) {
        return FabricDefinitions.readFolders(packScanner, "mobs", FabricMobRegistry::sections, FabricMobRegistry::parse, errors);
    }

    void apply(FabricDefinitions<MobDefinition> definitions) {
        active = definitions;
        LOGGER.info("Loaded {} BetterMob definition(s)", definitions.values().size());
    }

    private static Map<String, ConfigSection> sections(String fileId, ConfigSection root) {
        boolean manyMobs = !root.contains("Type") && root.getKeys(false).size() > 1;
        return manyMobs ? FabricDefinitions.topLevel(fileId, root) : MobDefinitionParser.extractSections(fileId, root);
    }

    private static MobDefinition parse(String id, ConfigSection section, BiConsumer<String, String> fieldError) {
        MobDefinition definition = MobDefinitionParser.parse(id.toLowerCase(Locale.ROOT), section, LOGGER::warn);
        if (definition == null) fieldError.accept("Type", "missing or invalid");
        return definition;
    }

    private void ensureDefaultTemplates() {
        if (!Files.exists(mobsDir)) {
            try {
                Files.createDirectories(mobsDir);
                saveDefaultTemplate("mobs/skeleton_knight.yml");
                saveDefaultTemplate("mobs/zombie_brute.yml");
                saveDefaultTemplate("mobs/nm_wumpus.yml");
            } catch (IOException e) {
                LOGGER.error("Failed to create default mobs directory at {}", mobsDir, e);
            }
        }
    }

    private void saveDefaultTemplate(String resourcePath) {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) return;
            Path target = mobsDir.resolve(new File(resourcePath).getName());
            if (!Files.exists(target)) {
                Files.copy(in, target);
                LOGGER.info("Created default template: {}", target.getFileName());
            }
        } catch (IOException e) {
            LOGGER.warn("Could not copy default template {}", resourcePath, e);
        }
    }

    public MobDefinition get(String id) {
        return active.get(id);
    }

    CompletableFuture<Suggestions> suggest(SuggestionsBuilder builder) {
        String typed = builder.getRemainingLowerCase();
        for (String id : active.values().keySet()) {
            if (id.startsWith(typed) || id.contains("_" + typed)) builder.suggest(id);
        }
        return builder.buildFuture();
    }

    public Map<String, MobDefinition> all() {
        return active.values();
    }
}
