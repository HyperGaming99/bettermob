package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.Cancellable;
import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import eu.northsoft.bettermob.platform.PlatformScheduler;
import eu.northsoft.bettermob.platform.Position;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public final class FabricScheduler implements PlatformScheduler {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");
    private static final int CLEANUP_TICKS = 20;

    private final Object lock = new Object();
    private final PriorityQueue<Scheduled> tasks = new PriorityQueue<>(Comparator
            .comparingLong((Scheduled task) -> task.dueTick)
            .thenComparingLong(task -> task.sequence));
    private volatile Thread serverThread;
    private boolean stopped;
    private long currentTick;
    private long sequence;

    public FabricScheduler() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> start());
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> stop());
    }

    @Override
    public void runLater(PlatformEntity entity, long ticks, Runnable task, Runnable retired) {
        schedule(entity, ticks, 0, task, retired);
    }

    @Override
    public Cancellable runTimer(PlatformEntity entity, long delay, long period, Runnable task) {
        if (period <= 0) return Cancellable.NONE;
        return schedule(entity, delay, period, task, null);
    }

    @Override
    public Cancellable runGlobalTimer(long period, Runnable task) {
        if (period <= 0) return Cancellable.NONE;
        return schedule(null, period, period, task, null);
    }

    @Override
    public boolean runOwned(PlatformEntity entity, Runnable task, Runnable retired) {
        if (!onServerThread()) {
            schedule(entity, 1, 0, task, retired);
            return false;
        }
        if (entity != null && !entity.isValid()) {
            if (retired != null) retired.run();
            return false;
        }
        task.run();
        return true;
    }

    @Override
    public boolean runOwnedAt(Position position, Runnable task, Runnable rejected) {
        return runOwned(null, task, rejected);
    }

    @Override
    public void runGlobal(Runnable task) {
        runOwned(null, task, null);
    }

    @Override
    public void runAsync(Runnable task) {
        Thread.startVirtualThread(() -> runSafely(task));
    }

    private boolean onServerThread() {
        Thread owner = serverThread;
        return owner == null || owner == Thread.currentThread();
    }

    private Cancellable schedule(PlatformEntity entity, long delay, long period, Runnable task, Runnable retired) {
        if (task == null) return Cancellable.NONE;
        synchronized (lock) {
            if (stopped) return Cancellable.NONE;
            Scheduled scheduled = new Scheduled(entity, currentTick + Math.max(1, delay), period, sequence++, task, retired);
            tasks.add(scheduled);
            return scheduled;
        }
    }

    void start() {
        serverThread = Thread.currentThread();
        synchronized (lock) {
            stopped = false;
        }
    }

    void tick() {
        List<Scheduled> due = new ArrayList<>();
        synchronized (lock) {
            currentTick++;
            while (!tasks.isEmpty() && tasks.peek().dueTick <= currentTick) {
                due.add(tasks.remove());
            }
            if (currentTick % CLEANUP_TICKS == 0) {
                tasks.removeIf(task -> (task.cancelled.get() || task.isOrphaned()) && due.add(task));
            }
        }
        for (Scheduled scheduled : due) {
            if (scheduled.cancelled.get()) continue;
            if (scheduled.isOrphaned()) {
                scheduled.cancel();
                runSafely(scheduled.retired);
                continue;
            }
            runSafely(scheduled.task);
            if (scheduled.period <= 0) {
                scheduled.cancel();
                continue;
            }
            synchronized (lock) {
                if (stopped || scheduled.cancelled.get()) continue;
                scheduled.dueTick = Math.max(scheduled.dueTick + scheduled.period, currentTick + 1);
                scheduled.sequence = sequence++;
                tasks.add(scheduled);
            }
        }
    }

    void stop() {
        synchronized (lock) {
            stopped = true;
            for (Scheduled task : tasks) task.cancel();
            tasks.clear();
            currentTick = 0;
            sequence = 0;
        }
    }

    int pending() {
        synchronized (lock) {
            return tasks.size();
        }
    }

    private static void runSafely(Runnable task) {
        if (task == null) return;
        try {
            task.run();
        } catch (Exception | LinkageError exception) {
            LOGGER.error("Scheduled BetterMob task failed", exception);
        }
    }

    private static final class Scheduled implements Cancellable {
        private final PlatformEntity entity;
        private final long period;
        private final Runnable task;
        private final Runnable retired;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private long dueTick;
        private long sequence;

        private Scheduled(PlatformEntity entity, long dueTick, long period, long sequence, Runnable task, Runnable retired) {
            this.entity = entity;
            this.dueTick = dueTick;
            this.period = period;
            this.sequence = sequence;
            this.task = task;
            this.retired = retired;
        }

        private boolean isOrphaned() {
            if (entity == null || entity.isValid()) return false;
            boolean finishesAfterDeath = period <= 0 && entity instanceof PlatformLivingEntity living && living.isDead();
            return !finishesAfterDeath;
        }

        @Override
        public void cancel() {
            cancelled.set(true);
        }
    }
}
