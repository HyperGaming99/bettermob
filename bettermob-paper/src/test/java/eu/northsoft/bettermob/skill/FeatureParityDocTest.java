package eu.northsoft.bettermob.skill;

import eu.northsoft.bettermob.mob.MobDefinition.SkillTrigger.Trigger;
import eu.northsoft.bettermob.skill.condition.ConditionRegistry;
import eu.northsoft.bettermob.skill.mechanic.BuiltinMechanics;
import eu.northsoft.bettermob.skill.mechanic.MechanicRegistry;
import eu.northsoft.bettermob.skill.target.CandidateFilters;
import eu.northsoft.bettermob.skill.target.TargeterRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class FeatureParityDocTest {
    @Test
    void listsEveryPaperMechanic() throws Exception {
        MechanicRegistry registry = new MechanicRegistry(null);
        BuiltinMechanics.registerAll(registry, null);
        Set<String> expected = names(registry, "entries");
        expected.add("cancelskill");
        assertEquals(expected, documented("Mechanics"));
    }

    @Test
    void listsEveryPaperTargeter() throws Exception {
        assertEquals(names(new TargeterRegistry(null), "targeters"), documented("Targeters"));
    }

    @Test
    void listsEveryPaperCondition() throws Exception {
        Set<String> expected = names(new ConditionRegistry(null), "conditions");
        expected.addAll(CandidateFilters.SPECIAL);
        assertEquals(expected, documented("Conditions"));
    }

    @Test
    void listsEveryTrigger() throws IOException {
        Set<Trigger> found = EnumSet.noneOf(Trigger.class);
        for (String name : documented("Triggers")) {
            Trigger trigger = Trigger.parse(name);
            assertNotNull(trigger, name);
            found.add(trigger);
        }
        assertEquals(EnumSet.allOf(Trigger.class), found);
    }

    private static Set<String> names(Object registry, String field) throws ReflectiveOperationException {
        var declared = registry.getClass().getDeclaredField(field);
        declared.setAccessible(true);
        Collection<?> names = ((Map<?, ?>) declared.get(registry)).keySet();
        return names.stream().map(String::valueOf).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> documented(String kind) throws IOException {
        Set<String> names = new TreeSet<>(column(kind + " on both platforms", 1));
        names.addAll(column(kind + " only on Paper", 2));
        return names;
    }

    private static Set<String> column(String heading, int column) throws IOException {
        String page = Files.readString(Path.of("../wiki/Feature-Parity.md"));
        String section = page.split("\n### " + heading + "\n", 2)[1].split("\n##", 2)[0];
        return section.lines().filter(line -> line.startsWith("| ")).skip(1)
                .map(line -> line.split("\\|")[column])
                .flatMap(cell -> Pattern.compile("`(?:@|~on)?([^`]+)`").matcher(cell).results())
                .map(match -> match.group(1).toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }
}
