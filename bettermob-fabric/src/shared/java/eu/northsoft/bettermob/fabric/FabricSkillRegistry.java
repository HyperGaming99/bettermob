package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.skill.SkillDefinition;
import eu.northsoft.bettermob.skill.SkillStep;
import eu.northsoft.bettermob.platform.ConfigSection;
import eu.northsoft.bettermob.util.ReloadError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

public final class FabricSkillRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");

    private final FabricPackScanner packScanner;
    private final Path skillsFolder;
    private volatile FabricDefinitions<SkillDefinition> active = FabricDefinitions.empty();

    public FabricSkillRegistry(FabricPackScanner packScanner) {
        this.packScanner = packScanner;
        this.skillsFolder = packScanner.dataFolder().resolve("skills");
    }

    public void load() {
        try {
            Files.createDirectories(skillsFolder);
        } catch (IOException e) {
            LOGGER.error("Could not create skills directory {}", skillsFolder, e);
        }
        apply(read(error -> LOGGER.error("Failed to load {}", error)));
    }

    FabricDefinitions<SkillDefinition> read(Consumer<ReloadError> errors) {
        return FabricDefinitions.readFolders(packScanner, "skills", FabricDefinitions::topLevel, (id, section, fieldError) -> parse(id, section), errors);
    }

    void apply(FabricDefinitions<SkillDefinition> definitions) {
        active = definitions;
        LOGGER.info("Loaded {} skill definition(s)", definitions.values().size());
    }

    public SkillDefinition get(String id) {
        return active.get(id);
    }

    public Set<String> ids() {
        return active.values().keySet();
    }

    public Map<String, String> fingerprints() {
        return active.fingerprints();
    }

    private SkillDefinition parse(String id, ConfigSection section) {
        List<String> conditions = stringList(section, "Conditions", "Condition");
        List<String> targetConditions = stringList(section, "TargetConditions", "TargetCondition");
        List<SkillStep> steps = new ArrayList<>();
        for (String line : stringList(section, "Skills", "Skill")) {
            SkillStep step = SkillStep.parse(line);
            if (step == null) LOGGER.warn("Skill '{}' has an invalid line: {}", id, line);
            else steps.add(step);
        }
        return new SkillDefinition(id, conditions, targetConditions, List.copyOf(steps),
                section.getDouble("Cooldown", 0), parseArguments(section.getConfigurationSection("Arguments")));
    }

    private static Map<String, String> parseArguments(ConfigSection section) {
        if (section == null) return Map.of();
        Map<String, String> arguments = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            Object value = section.get(key);
            if (value != null && !section.isConfigurationSection(key)) {
                arguments.put(key.toLowerCase(Locale.ROOT), String.valueOf(value));
            }
        }
        return Map.copyOf(arguments);
    }

    private static List<String> stringList(ConfigSection section, String pluralKey, String singularKey) {
        if (section.isList(pluralKey)) return section.getStringList(pluralKey);
        if (section.isList(singularKey)) return section.getStringList(singularKey);
        return List.of();
    }
}
