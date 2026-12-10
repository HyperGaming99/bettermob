package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.skill.SkillDefinition;
import eu.northsoft.bettermob.skill.SkillStep;
import eu.northsoft.bettermob.pack.YamlFiles;
import eu.northsoft.bettermob.platform.ConfigSection;
import eu.northsoft.bettermob.platform.YamlConfig;
import eu.northsoft.bettermob.util.Duplicates;
import eu.northsoft.bettermob.util.ReloadDiff;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class FabricSkillRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");

    private final FabricPackScanner packScanner;
    private final Path skillsFolder;
    private volatile Map<String, SkillDefinition> skills = Map.of();
    private volatile Map<String, String> fingerprints = Map.of();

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

        Map<String, SkillDefinition> loaded = new LinkedHashMap<>();
        Map<String, String> prints = new LinkedHashMap<>();
        Duplicates duplicates = new Duplicates();
        for (File sourceFolder : packScanner.foldersFor("skills")) {
            for (File file : YamlFiles.collect(sourceFolder)) {
                try {
                    ConfigSection root = YamlConfig.load(file);
                    for (String id : root.getKeys(false)) {
                        ConfigSection section = root.getConfigurationSection(id);
                        if (section == null) continue;
                        String key = id.toLowerCase(Locale.ROOT);
                        if (loaded.containsKey(key)) {
                            duplicates.add(id, sourceFolder.getPath());
                            continue;
                        }
                        SkillDefinition skill = parse(id, section);
                        loaded.put(key, skill);
                        prints.put(key, ReloadDiff.fingerprint(section.getValues(true)));
                    }
                } catch (Exception e) {
                    LOGGER.error("Failed to load skill file {}: {}", file, e.getMessage());
                }
            }
        }
        duplicates.report((duplicate, folder, count) ->
                LOGGER.warn("Duplicate skill '{}' found in {} (count: {})", duplicate, folder, count));
        skills = Collections.unmodifiableMap(loaded);
        fingerprints = Collections.unmodifiableMap(prints);
        LOGGER.info("Loaded {} skill definition(s)", loaded.size());
    }

    public SkillDefinition get(String id) {
        return id == null ? null : skills.get(id.toLowerCase(Locale.ROOT));
    }

    public Set<String> ids() {
        return skills.keySet();
    }

    public Map<String, String> fingerprints() {
        return fingerprints;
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
