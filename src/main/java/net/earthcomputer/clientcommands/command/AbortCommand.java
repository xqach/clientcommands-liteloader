package net.earthcomputer.clientcommands.command;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.task.TaskManager;

public class AbortCommand extends ClientCommand {
    public AbortCommand() {
        super("cabort", "/cabort");
    }

    @Override
    public void run(String[] args) {
        if (!TaskManager.abortTasks()) {
            throw new CommandError("No task to abort");
        }
        Chat.print("Successfully aborted the current task");
    }
}
