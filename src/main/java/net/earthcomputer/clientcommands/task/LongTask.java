package net.earthcomputer.clientcommands.task;

import net.earthcomputer.clientcommands.Chat;

public abstract class LongTask {
    private int ticks;
    private boolean finished;

    public void start() {
    }

    public void cleanup() {
    }

    final void tick() {
        if (++ticks > getTimeout()) {
            Chat.error("The task timed out");
            TaskManager.abortTasks();
        } else {
            taskTick();
        }
    }

    protected abstract void taskTick();

    protected int getTimeout() {
        return 100;
    }

    protected final void setFinished() {
        finished = true;
    }

    public final boolean isFinished() {
        return finished;
    }
}
