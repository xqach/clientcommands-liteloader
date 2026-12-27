package net.earthcomputer.clientcommands.task;

import java.util.ArrayDeque;
import java.util.Queue;

public final class TaskManager {
    private static final Queue<LongTask> QUEUE = new ArrayDeque<>();
    private static LongTask current;

    public static void addLongTask(LongTask task) {
        QUEUE.add(task);
    }

    public static boolean isBusy() {
        return current != null || !QUEUE.isEmpty();
    }

    public static boolean abortTasks() {
        boolean wasBusy = isBusy();
        QUEUE.clear();
        if (current != null) {
            current.cleanup();
            current = null;
        }
        return wasBusy;
    }

    public static void tick() {
        while (true) {
            if (current == null) {
                current = QUEUE.poll();
                if (current == null) {
                    return;
                }
                current.start();
            }
            if (!current.isFinished()) {
                current.tick();
            }
            if (current != null) {
                if (!current.isFinished()) {
                    return;
                }
                current.cleanup();
                current = null;
            }
        }
    }
}
