package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.platform.Cancellable;
import eu.northsoft.bettermob.platform.PlatformEntity;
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
    private final Object lock = new Object();
    private final PriorityQueue<Scheduled> tasks = new PriorityQueue<>(Comparator
            .comparingLong((Scheduled task) -> task.dueTick)
            .thenComparingLong(task -> task.sequence));
    private long currentTick;
    private long sequence;

    public FabricScheduler() {
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> clear());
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
        if (entity != null && !entity.isValid()) {
            if (retired != null) retired.run();
            return false;
        }
        task.run();
        return true;
    }

    @Override
    public boolean runOwnedAt(Position position, Runnable task, Runnable rejected) {
        task.run();
        return true;
    }

    @Override
    public void runGlobal(Runnable task) {
        task.run();
    }

    @Override
    public void runAsync(Runnable task) {
        Thread.startVirtualThread(task);
    }

    private Cancellable schedule(PlatformEntity entity, long delay, long period, Runnable task, Runnable retired) {
        if (task == null) return Cancellable.NONE;
        Scheduled scheduled;
        synchronized (lock) {
            scheduled = new Scheduled(entity, currentTick + Math.max(1, delay), period, sequence++, task, retired);
            tasks.add(scheduled);
        }
        return scheduled;
    }

    private void tick() {
        List<Scheduled> due = new ArrayList<>();
        synchronized (lock) {
            currentTick++;
            while (!tasks.isEmpty() && tasks.peek().dueTick <= currentTick) {
                due.add(tasks.remove());
            }
        }
        for (Scheduled scheduled : due) {
            if (scheduled.cancelled.get()) continue;
            if (scheduled.entity != null && !scheduled.entity.isValid()) {
                if (scheduled.retired != null) scheduled.retired.run();
                scheduled.cancel();
                continue;
            }
            try {
                scheduled.task.run();
            } catch (Throwable throwable) {
                LOGGER.error("Scheduled BetterMob task failed", throwable);
            }
            if (scheduled.period > 0 && !scheduled.cancelled.get()) {
                synchronized (lock) {
                    scheduled.dueTick = Math.max(scheduled.dueTick + scheduled.period, currentTick + 1);
                    scheduled.sequence = sequence++;
                    tasks.add(scheduled);
                }
            } else {
                scheduled.cancel();
            }
        }
    }

    private void clear() {
        synchronized (lock) {
            for (Scheduled task : tasks) task.cancel();
            tasks.clear();
            currentTick = 0;
            sequence = 0;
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

        @Override
        public void cancel() {
            cancelled.set(true);
        }
    }
}
