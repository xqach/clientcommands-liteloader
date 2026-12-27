package net.earthcomputer.clientcommands.command;

import java.util.Arrays;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.Startup;

public class StartupCommand extends ClientCommand {
    public StartupCommand() {
        super("cstartup", "/cstartup <add command...|remove number|list>");
    }

    @Override
    public void run(String[] args) {
        if (args.length >= 2 && args[0].equals("add")) {
            Startup.commands().add(String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            Startup.save();
            Chat.print("Added, it will run every time you join a world");
        } else if (args.length == 2 && args[0].equals("remove") && args[1].matches("\\d{1,4}")) {
            int index = Integer.parseInt(args[1]) - 1;
            if (index < 0 || index >= Startup.commands().size()) {
                throw new CommandError("No command with that number");
            }
            Chat.print("Removed " + Startup.commands().remove(index));
            Startup.save();
        } else if (args.length == 1 && args[0].equals("list")) {
            for (int i = 0; i < Startup.commands().size(); i++) {
                Chat.print((i + 1) + ". " + Startup.commands().get(i));
            }
            Chat.print(Startup.commands().size() + " startup commands");
        } else {
            throw wrongUsage();
        }
    }

    @Override
    public List<String> complete(String[] args) {
        return args.length == 1 ? Arrays.asList("add", "remove", "list") : super.complete(args);
    }
}
