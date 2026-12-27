package net.earthcomputer.clientcommands.command;

import net.earthcomputer.clientcommands.Chat;

public class NoteCommand extends ClientCommand {
    public NoteCommand() {
        super("cnote", "/cnote <message>");
    }

    @Override
    public void run(String[] args) {
        if (args.length == 0) {
            throw wrongUsage();
        }
        Chat.print(String.join(" ", args));
    }
}
