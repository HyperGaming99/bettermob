package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.util.ReloadDiff;
import eu.northsoft.bettermob.util.ReloadError;
import eu.northsoft.bettermob.util.ReloadReport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class FabricReload {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");

    private FabricReload() {}

    static ReloadReport run(FabricPackScanner scanner, FabricItemRegistry items, FabricDropRegistry drops,
                            FabricSkillRegistry skills, FabricMobRegistry mobs, FabricSpawnerManager spawners,
                            FabricMobManager living) {
        List<ReloadError> errors = new ArrayList<>();
        scanner.checkConfig(errors::add);
        var newItems = items.read(errors::add);
        var newDrops = drops.read(errors::add);
        var newSkills = skills.read(errors::add);
        var newMobs = mobs.read(errors::add);
        var newSpawners = spawners.read(errors::add);
        if (!errors.isEmpty()) {
            errors.forEach(error -> LOGGER.error("Reload rejected by {}", error));
            return ReloadReport.rejected(errors);
        }

        Map<String, ReloadDiff> diffs = new LinkedHashMap<>();
        ReloadDiff mobDiff = ReloadDiff.of(mobs.fingerprints(), newMobs.fingerprints());
        diffs.put("mobs", mobDiff);
        diffs.put("skills", ReloadDiff.of(skills.fingerprints(), newSkills.fingerprints()));
        diffs.put("items", ReloadDiff.of(items.fingerprints(), newItems.fingerprints()));
        diffs.put("droptables", ReloadDiff.of(drops.fingerprints(), newDrops.fingerprints()));
        diffs.put("spawners", ReloadDiff.of(spawners.fingerprints(), newSpawners.fingerprints()));

        items.apply(newItems);
        drops.apply(newDrops);
        skills.apply(newSkills);
        mobs.apply(newMobs);
        spawners.apply(newSpawners);

        int affected = living.livingOf(new HashSet<>(mobDiff.changed()));
        return new ReloadReport(living.reloadLiving(mobs), diffs, affected);
    }
}
