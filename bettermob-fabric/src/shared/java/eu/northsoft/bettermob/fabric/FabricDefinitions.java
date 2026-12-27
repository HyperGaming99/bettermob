package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.pack.YamlFiles;
import eu.northsoft.bettermob.platform.ConfigSection;
import eu.northsoft.bettermob.platform.YamlConfig;
import eu.northsoft.bettermob.util.Duplicates;
import eu.northsoft.bettermob.util.ReloadDiff;
import eu.northsoft.bettermob.util.ReloadError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

record FabricDefinitions<T>(Map<String, T> values, Map<String, String> fingerprints) {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");

    @FunctionalInterface
    interface Sections {
        Map<String, ConfigSection> of(String fileId, ConfigSection root);
    }

    @FunctionalInterface
    interface Parser<T> {
        T parse(String id, ConfigSection section, BiConsumer<String, String> fieldError);
    }

    static <T> FabricDefinitions<T> empty() {
        return new FabricDefinitions<>(Map.of(), Map.of());
    }

    static <T> FabricDefinitions<T> readFolders(FabricPackScanner scanner, String kind, Sections sections,
                                                Parser<T> parser, Consumer<ReloadError> errors) {
        FabricDefinitions<T> result = new FabricDefinitions<>(new LinkedHashMap<>(), new LinkedHashMap<>());
        Duplicates duplicates = new Duplicates();
        for (File folder : scanner.foldersFor(kind)) {
            for (File file : YamlFiles.collect(folder)) {
                result.readInto(file, scanner.nameOf(file), sections, parser, errors, id -> duplicates.add(id, folder.getPath()));
            }
        }
        duplicates.report((id, folder, count) ->
                LOGGER.warn("Duplicate ID '{}' in {} found in {} (count: {})", id, kind, folder, count));
        return result.sealed();
    }

    static <T> FabricDefinitions<T> readFile(File file, Parser<T> parser, Consumer<ReloadError> errors) {
        FabricDefinitions<T> result = new FabricDefinitions<>(new LinkedHashMap<>(), new LinkedHashMap<>());
        if (file.exists()) {
            result.readInto(file, file.getName(), FabricDefinitions::topLevel, parser, errors,
                    id -> LOGGER.warn("Duplicate ID '{}' in {}", id, file.getName()));
        }
        return result.sealed();
    }

    static Map<String, ConfigSection> topLevel(String fileId, ConfigSection root) {
        Map<String, ConfigSection> sections = new LinkedHashMap<>();
        for (String id : root.getKeys(false)) sections.put(id, root.getConfigurationSection(id));
        return sections;
    }

    private void readInto(File file, String name, Sections sections, Parser<T> parser,
                          Consumer<ReloadError> errors, Consumer<String> duplicate) {
        Map<String, ConfigSection> found;
        try {
            found = sections.of(idOf(file), YamlConfig.load(file));
        } catch (Exception exception) {
            errors.accept(ReloadError.of(name, "", exception));
            return;
        }
        found.forEach((id, section) -> {
            if (section == null) {
                errors.accept(new ReloadError(name, id, "expected indented fields below this key"));
                return;
            }
            String key = id.toLowerCase(Locale.ROOT);
            if (values.containsKey(key)) {
                duplicate.accept(id);
                return;
            }
            try {
                T value = parser.parse(id, section, (field, message) ->
                        errors.accept(new ReloadError(name, id + "." + field, message)));
                if (value == null) return;
                values.put(key, value);
                fingerprints.put(key, ReloadDiff.fingerprint(section));
            } catch (Exception exception) {
                errors.accept(ReloadError.of(name, id, exception));
            }
        });
    }

    T get(String id) {
        return id == null ? null : values.get(id.toLowerCase(Locale.ROOT));
    }

    private FabricDefinitions<T> sealed() {
        return new FabricDefinitions<>(Collections.unmodifiableMap(values), Collections.unmodifiableMap(fingerprints));
    }

    private static String idOf(File file) {
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
