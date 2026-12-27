package net.earthcomputer.clientcommands.command;

import net.earthcomputer.clientcommands.Relogger;

public class RelogCommand extends ClientCommand {
    public RelogCommand() {
        super("crelog", "/crelog");
    }

    @Override
    public void run(String[] args) {
        Relogger.request();
    }
}
