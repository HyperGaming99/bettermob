package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.Cancellable;
import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.PlatformWorld;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.platform.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FabricSchedulerTest {
    private final FabricScheduler scheduler = new FabricScheduler();
    private final List<String> log = new ArrayList<>();
    private final Mob mob = new Mob();

    @BeforeEach
    void startServer() {
        scheduler.start();
    }

    @Test
    void serverThreadRunsAtOnceAndOtherThreadsWaitForTheTick() throws InterruptedException {
        assertTrue(scheduler.runOwned(mob, note("direct")));
        assertEquals(List.of("direct"), log);

        Thread other = Thread.startVirtualThread(() -> {
            scheduler.runGlobal(note("global"));
            assertFalse(scheduler.runOwned(mob, note("owned")));
            assertFalse(scheduler.runOwnedAt(new Position("world", 0, 0, 0, 0, 0), note("at")));
        });
        other.join();
        assertEquals(List.of("direct"), log);

        scheduler.tick();
        assertEquals(List.of("direct", "global", "owned", "at"), log);
    }

    @Test
    void failingTasksAndCallbacksDoNotStopTheTick() {
        scheduler.runLater(mob, 1, () -> {
            throw new IllegalStateException("task");
        });
        scheduler.runLater(new Mob().removed(), 1, note("never"), () -> {
            throw new IllegalStateException("retired");
        });
        scheduler.runLater(mob, 1, note("next"));
        scheduler.tick();
        assertEquals(List.of("next"), log);
        assertEquals(0, scheduler.pending());
    }

    @Test
    void tasksOfARemovedMobEndEarlyAndRetireOnce() {
        scheduler.runLater(mob, 72_000, note("later"), note("retired"));
        scheduler.runTimer(mob, 72_000, 72_000, note("timer"));
        scheduler.runGlobalTimer(72_000, note("global"));
        mob.removed();
        ticks(20);
        assertEquals(List.of("retired"), log);
        assertEquals(1, scheduler.pending());
    }

    @Test
    void cancelledTasksLeaveTheQueue() {
        Cancellable timer = scheduler.runTimer(mob, 5, 5, note("timer"));
        ticks(10);
        timer.cancel();
        ticks(20);
        assertEquals(List.of("timer", "timer"), log);
        assertEquals(0, scheduler.pending());
    }

    @Test
    void delayedTaskOfADeadMobStillRunsButItsTimersEnd() {
        scheduler.runLater(mob, 30, note("later"), note("retired"));
        scheduler.runTimer(mob, 5, 5, note("timer"));
        mob.health = 0;
        mob.removed();
        ticks(40);
        assertEquals(List.of("later"), log);
        assertEquals(0, scheduler.pending());
    }

    @Test
    void nothingRunsAfterTheServerStoppedUntilTheNextOneStarts() throws InterruptedException {
        scheduler.runLater(mob, 1, note("old world"));
        scheduler.stop();
        Thread.startVirtualThread(() -> scheduler.runGlobal(note("late"))).join();
        assertEquals(0, scheduler.pending());

        scheduler.start();
        scheduler.runLater(mob, 1, note("new world"));
        scheduler.tick();
        assertEquals(List.of("new world"), log);
    }

    private Runnable note(String text) {
        return () -> log.add(text);
    }

    private void ticks(int count) {
        for (int i = 0; i < count; i++) scheduler.tick();
    }

    private static final class Mob implements PlatformLivingEntity {
        private final UUID uuid = UUID.randomUUID();
        private boolean removed;
        private double health = 20;

        private Mob removed() {
            removed = true;
            return this;
        }

        @Override public UUID uuid() { return uuid; }
        @Override public String typeKey() { return "minecraft:zombie"; }
        @Override public Position position() { return new Position("world", 0, 0, 0, 0, 0); }
        @Override public PlatformWorld world() { return null; }
        @Override public boolean isValid() { return !removed && health > 0; }
        @Override public void teleport(Position position) {}
        @Override public Vec3 velocity() { return new Vec3(0, 0, 0); }
        @Override public void velocity(Vec3 velocity) {}
        @Override public void remove() { removed = true; }
        @Override public Object handle() { return this; }
        @Override public double health() { return health; }
        @Override public void health(double health) { this.health = health; }
        @Override public double maxHealth() { return 20; }
        @Override public void maxHealth(double maxHealth) {}
        @Override public void damage(double amount, PlatformEntity source) { health -= amount; }
    }
}
