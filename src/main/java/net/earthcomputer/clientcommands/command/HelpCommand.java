package net.earthcomputer.clientcommands.command;

import net.earthcomputer.clientcommands.Chat;

public class HelpCommand extends ClientCommand {
    public HelpCommand() {
        super("chelp", "/chelp");
    }

    @Override
    public void run(String[] args) {
        Chat.print("\u00a72--- Client commands ---");
        for (ClientCommand command : CommandManager.commands().values()) {
            Chat.print(command.usage);
        }
    }
}
