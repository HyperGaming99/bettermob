package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.skill.core.CoreSkillEngine;
import eu.northsoft.bettermob.util.ReloadReport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricReloadTest {
    @TempDir
    Path data;

    private FabricPackScanner scanner;
    private FabricItemRegistry items;
    private FabricDropRegistry drops;
    private FabricSkillRegistry skills;
    private FabricMobRegistry mobs;
    private FabricSpawnerManager spawners;
    private FabricMobManager living;

    @BeforeEach
    void loadValidState() throws IOException {
        write("mobs/guard.yml", "Type: ZOMBIE\nHealth: 20\n");
        write("skills/burst.yml", "burst:\n  Skills:\n    - damage{a=1}\n");
        write("droptables/loot.yml", "loot:\n  Drops:\n    - DIAMOND 1 1\n");
        write("spawners.yml", "camp:\n  mob: guard\n  world: minecraft:overworld\n");
        scanner = new FabricPackScanner(data);
        items = new FabricItemRegistry(scanner);
        drops = new FabricDropRegistry(scanner, items);
        skills = new FabricSkillRegistry(scanner);
        mobs = new FabricMobRegistry(scanner);
        spawners = new FabricSpawnerManager(null, data.resolve("spawners.yml"));
        living = new FabricMobManager(null, new CoreSkillEngine(),
                new FabricModels(new FabricBetterModelService(), message -> { }));
        items.load();
        drops.load();
        skills.load();
        mobs.load();
        spawners.load();
    }

    @Test
    void brokenFileKeepsEveryRegistryOnTheLastValidState() throws IOException {
        write("mobs/guard.yml", "Type: SKELETON\nHealth: 99\n");
        write("mobs/fresh.yml", "Type: ZOMBIE\n");
        write("skills/burst.yml", "burst:\n  Skills:\n    - damage{a=1}\n   broken: [\n");

        ReloadReport report = reload();

        assertTrue(report.isRejected());
        assertEquals(1, report.errors().size());
        assertEquals("skills/burst.yml", report.errors().get(0).file());
        assertTrue(report.errors().get(0).message().contains("line "), report.errors().get(0).message());
        assertEquals("ZOMBIE", mobs.get("guard").type);
        assertNull(mobs.get("fresh"));
        assertNotNull(skills.get("burst"));
    }

    @Test
    void brokenSpawnerFileKeepsSpawnersAndTheirCounters() throws IOException {
        UUID mob = UUID.randomUUID();
        spawners.track(mob, Set.of(FabricSpawnerManager.tagOf("camp")));
        write("spawners.yml", "camp:\n  mob: guard\n world: [\n");

        assertTrue(reload().isRejected());
        assertEquals(Set.of(mob), spawners.spawners().get("camp").alive());
    }

    @Test
    void missingIndentationIsAnErrorAndNotARemoval() throws IOException {
        UUID mob = UUID.randomUUID();
        spawners.track(mob, Set.of(FabricSpawnerManager.tagOf("camp")));
        write("spawners.yml", "camp:\nmob: guard\nworld: minecraft:overworld\n");
        write("droptables/loot.yml", "loot:\nDrops:\n  - DIAMOND 1 1\n");
        write("mobs/pack.yml", "first:\n  Type: ZOMBIE\nsecond:\n");

        List<String> errors = reload().errors().stream().map(Object::toString).toList();

        assertTrue(errors.contains("spawners.yml [camp]: expected indented fields below this key"), errors.toString());
        assertTrue(errors.contains("droptables/loot.yml [loot]: expected indented fields below this key"), errors.toString());
        assertTrue(errors.contains("mobs/pack.yml [second]: expected indented fields below this key"), errors.toString());
        assertEquals(Set.of(mob), spawners.spawners().get("camp").alive());
        assertNotNull(drops.get("loot"));
    }

    @Test
    void collectsAllErrorsWithFileAndPath() throws IOException {
        write("packs/ruins/Mobs/ghost.yml", "Type: ''\n");
        write("spawners.yml", "camp:\n  mob: guard\n");
        write("droptables/loot.yml", "just text\n");

        List<String> errors = reload().errors().stream().map(Object::toString).toList();

        assertEquals(List.of(
                "droptables/loot.yml: expected keys with values at the top level",
                "packs/ruins/Mobs/ghost.yml [ghost.Type]: missing or invalid",
                "spawners.yml [camp.world]: is required"), errors);
    }

    @Test
    void brokenConfigDoesNotEnableDisabledPacks() throws IOException {
        write("packs/ruins/Mobs/ghost.yml", "Type: ZOMBIE\n");
        write("config.yml", "DisabledPacks: [ruins\n");

        assertTrue(reload().isRejected());
        assertNull(mobs.get("ghost"));
    }

    @Test
    void validReloadReplacesDefinitionsWithoutLeftovers() throws IOException {
        Files.delete(data.resolve("skills/burst.yml"));
        write("skills/wave.yml", "wave:\n  Skills:\n    - damage{a=2}\n");
        write("mobs/guard.yml", "Type: SKELETON\n");

        ReloadReport report = reload();

        assertFalse(report.isRejected());
        assertEquals(List.of("wave"), report.diffs().get("skills").added());
        assertEquals(List.of("burst"), report.diffs().get("skills").removed());
        assertEquals(List.of("guard"), report.diffs().get("mobs").changed());
        assertEquals(Set.of("wave"), skills.ids());
        assertEquals("SKELETON", mobs.get("guard").type);
        assertTrue(reload().diffs().values().stream().allMatch(diff -> diff.isEmpty()));
    }

    private ReloadReport reload() {
        return FabricReload.run(scanner, items, drops, skills, mobs, spawners, living);
    }

    private void write(String path, String content) throws IOException {
        Path file = data.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
