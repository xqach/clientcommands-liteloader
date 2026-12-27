package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.earthcomputer.clientcommands.Aliases;
import net.earthcomputer.clientcommands.Chat;

public class AliasCommand extends ClientCommand {
    public AliasCommand() {
        super("calias", "/calias <add name command...|remove name|list>");
    }

    @Override
    public void run(String[] args) {
        if (args.length == 1 && args[0].equals("list")) {
            Aliases.all().forEach((name, target) -> Chat.print("/" + name + " -> " + target));
            Chat.print(Aliases.all().size() + " aliases");
        } else if (args.length >= 3 && args[0].equals("add")) {
            String name = args[1].replace("/", "");
            if (name.isEmpty() || CommandManager.commands().containsKey(name)) {
                throw new CommandError("That name is not available");
            }
            Aliases.all().put(name, String.join(" ", Arrays.copyOfRange(args, 2, args.length)));
            Aliases.save();
            Chat.print("Added /" + name);
        } else if (args.length == 2 && args[0].equals("remove")) {
            if (Aliases.all().remove(args[1].replace("/", "")) == null) {
                throw new CommandError("No such alias");
            }
            Aliases.save();
            Chat.print("Removed");
        } else {
            throw wrongUsage();
        }
    }

    @Override
    public List<String> complete(String[] args) {
        if (args.length == 1) {
            return Arrays.asList("add", "remove", "list");
        }
        if (args.length == 2 && args[0].equals("remove")) {
            return new ArrayList<>(Aliases.all().keySet());
        }
        return super.complete(args);
    }
}
