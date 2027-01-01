package dev.osc;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Runs work a number of server ticks from now. */
public final class Scheduler {
    private static final class Task {
        int ticks;
        final Runnable run;
        Task(int ticks, Runnable run) { this.ticks = ticks; this.run = run; }
    }

    private static final List<Task> TASKS = new ArrayList<>();
    private static final List<Task> ADDED = new ArrayList<>();

    public static void later(int ticks, Runnable run) { ADDED.add(new Task(ticks, run)); }

    static void tick() {
        TASKS.addAll(ADDED);
        ADDED.clear();
        for (Iterator<Task> it = TASKS.iterator(); it.hasNext(); ) {
            Task t = it.next();
            if (--t.ticks <= 0) {
                it.remove();
                t.run.run();
            }
        }
    }

    static void clear() {
        TASKS.clear();
        ADDED.clear();
    }
}
