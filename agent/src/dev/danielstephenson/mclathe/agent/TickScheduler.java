package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.Scheduler;
import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Tasks counted in server ticks, run from the server_tick hook on the server thread. */
final class TickScheduler {
    private final ConcurrentLinkedQueue<Entry> tasks = new ConcurrentLinkedQueue<>();
    private long now;

    private static final class Entry implements Scheduler.Task {
        final String modId;
        final Runnable task;
        final long period; // 0 = once
        long due;
        volatile boolean cancelled;

        Entry(String modId, Runnable task, long due, long period) {
            this.modId = modId;
            this.task = task;
            this.due = due;
            this.period = period;
        }

        @Override public void cancel() { cancelled = true; }
        @Override public boolean isCancelled() { return cancelled; }
    }

    Scheduler forMod(String modId) {
        return new Scheduler() {
            @Override public Task runLater(long delayTicks, Runnable task) {
                return add(modId, task, Math.max(0, delayTicks), 0);
            }

            @Override public Task runEvery(long periodTicks, Runnable task) {
                long p = Math.max(1, periodTicks);
                return add(modId, task, p, p);
            }
        };
    }

    private Scheduler.Task add(String modId, Runnable task, long delay, long period) {
        if (task == null) {
            throw new IllegalArgumentException("task is null");
        }
        Entry e = new Entry(modId, task, now + Math.max(1, delay), period);
        tasks.add(e);
        return e;
    }

    /** One server tick: runs every task that is due. */
    void tick() {
        now++;
        for (Iterator<Entry> it = tasks.iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (e.cancelled) {
                it.remove();
                continue;
            }
            if (e.due > now) {
                continue;
            }
            try {
                e.task.run();
            } catch (Throwable t) {
                System.err.println("[mc-lathe] mod " + e.modId + " failed in a scheduled task: " + t);
            }
            if (e.period == 0) {
                e.cancelled = true;
                it.remove();
            } else {
                e.due = now + e.period;
            }
        }
    }

    int size() {
        return tasks.size();
    }
}
