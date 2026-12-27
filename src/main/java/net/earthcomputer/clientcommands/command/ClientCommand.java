package net.earthcomputer.clientcommands.command;

import java.util.Collections;
import java.util.List;

public abstract class ClientCommand {
    public final String name;
    public final String usage;

    protected ClientCommand(String name, String usage) {
        this.name = name;
        this.usage = usage;
    }

    public abstract void run(String[] args);

    /** Options for the last element of args. Filtering by prefix is done by the caller. */
    public List<String> complete(String[] args) {
        return Collections.emptyList();
    }

    protected CommandError wrongUsage() {
        return new CommandError("Usage: " + usage);
    }
}
