package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.Cancellable;
import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformScheduler;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.skill.core.CoreSkillContext;
import eu.northsoft.bettermob.skill.core.CoreSkillEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FabricNamedSkillsTest {
    private static final class ManualScheduler implements PlatformScheduler {
        private final List<Long> delays = new ArrayList<>();
        private final List<Runnable> pending = new ArrayList<>();

        @Override
        public void runLater(PlatformEntity entity, long ticks, Runnable task, Runnable retired) {
            delays.add(ticks);
            pending.add(task);
        }

        @Override public Cancellable runTimer(PlatformEntity entity, long delay, long period, Runnable task) { return Cancellable.NONE; }
        @Override public Cancellable runGlobalTimer(long period, Runnable task) { return Cancellable.NONE; }
        @Override public boolean runOwned(PlatformEntity entity, Runnable task, Runnable retired) { task.run(); return true; }
        @Override public boolean runOwnedAt(Position position, Runnable task, Runnable rejected) { task.run(); return true; }
        @Override public void runGlobal(Runnable task) { task.run(); }
        @Override public void runAsync(Runnable task) { task.run(); }
    }

    @Test
    void runsNamedSkillWithArgumentsAndResumesAfterDelay(@TempDir Path tempDir) throws IOException {
        Files.createDirectories(tempDir.resolve("skills"));
        Files.writeString(tempDir.resolve("skills/burst.yml"), """
                burst:
                  Arguments:
                    hit: 4
                    tail: end
                  Skills:
                    - record{v=<arg.hit>}
                    - delay 10
                    - record{v=<arg.tail>}
                """);
        FabricSkillRegistry registry = new FabricSkillRegistry(new FabricPackScanner(tempDir));
        registry.load();
        CoreSkillEngine engine = new CoreSkillEngine();
        ManualScheduler scheduler = new ManualScheduler();
        List<String> recorded = new ArrayList<>();
        engine.registerMechanic("record", (context, target, params) -> recorded.add(params.get("v")));
        FabricNamedSkills.register(engine, registry, scheduler);

        engine.executeInline("[ - skill{s=burst;hit=6} - randomskill{s=burst} ]", new CoreSkillContext(null));

        assertEquals(List.of("6", "4"), recorded);
        assertEquals(List.of(10L, 10L), scheduler.delays);
        scheduler.pending.forEach(Runnable::run);
        assertEquals(List.of("6", "4", "end", "end"), recorded);
    }
}
