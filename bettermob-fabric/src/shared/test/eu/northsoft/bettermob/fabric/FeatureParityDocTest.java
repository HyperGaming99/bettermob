package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.mob.MobDefinition.SkillTrigger.Trigger;
import eu.northsoft.bettermob.skill.core.CoreSkillEngine;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FeatureParityDocTest {
    private static final Path MOB_MANAGER = Path.of("src/main/java/eu/northsoft/bettermob/fabric/FabricMobManager.java");
    private static final Path ACTIVE_MOB = Path.of("../bettermob-fabric/src/shared/java/eu/northsoft/bettermob/fabric/ActiveFabricMob.java");

    @Test
    void listsEveryFabricMechanic() throws Exception {
        Set<String> expected = registered("mechanics");
        expected.add("cancelskill");
        assertEquals(expected, column("Mechanics on both platforms", 1));
    }

    @Test
    void listsEveryFabricTargeter() throws Exception {
        Set<String> documented = new TreeSet<>(column("Targeters on both platforms", 1));
        documented.addAll(column("Targeters only on Fabric", 2));
        assertEquals(registered("targeters"), documented);
    }

    @Test
    void listsEveryFabricCondition() throws Exception {
        Set<String> expected = registered("conditions");
        expected.addAll(Set.of("isplayer", "iscaster", "ismob"));
        assertEquals(expected, column("Conditions on both platforms", 1));
    }

    @Test
    void listsEveryTriggerFabricFires() throws IOException {
        Set<Trigger> documented = EnumSet.noneOf(Trigger.class);
        for (String name : column("Triggers on both platforms", 1)) documented.add(Trigger.parse(name));
        Set<Trigger> fired = Pattern.compile("SkillTrigger\\.Trigger\\.([A-Z]+)")
                .matcher(Files.readString(MOB_MANAGER) + Files.readString(ACTIVE_MOB)).results()
                .map(match -> Trigger.valueOf(match.group(1)))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(Trigger.class)));
        assertEquals(fired, documented);
    }

    private static Set<String> registered(String field) throws ReflectiveOperationException {
        BetterMobFabricMod mod = new BetterMobFabricMod();
        var register = BetterMobFabricMod.class.getDeclaredMethod("registerMechanics");
        register.setAccessible(true);
        register.invoke(mod);
        var declared = CoreSkillEngine.class.getDeclaredField(field);
        declared.setAccessible(true);
        return ((Map<?, ?>) declared.get(mod.skillEngine())).keySet().stream()
                .map(String::valueOf).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> column(String heading, int column) throws IOException {
        String page = Files.readString(Path.of("../wiki/Feature-Parity.md"));
        String section = page.split("\n### " + heading + "\n", 2)[1].split("\n##", 2)[0];
        return section.lines().filter(line -> line.startsWith("| ")).skip(1)
                .map(line -> line.split("\\|")[column])
                .flatMap(cell -> Pattern.compile("`(?:@|~on)?([^`]+)`").matcher(cell).results())
                .map(match -> match.group(1).toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
