package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.TempRules;

public class TempRuleCommand extends ClientCommand {
    public TempRuleCommand() {
        super("ctemprule", "/ctemprule <get|set|reset|list> [rule] [true|false]");
    }

    @Override
    public void run(String[] args) {
        if (args.length == 1 && args[0].equals("list")) {
            TempRules.all().keySet().forEach(name -> Chat.print("- " + name));
            return;
        }
        if (args.length < 2) {
            throw wrongUsage();
        }
        String rule = args[1];
        if (!TempRules.all().containsKey(rule)) {
            throw new CommandError("No such TempRule as " + rule);
        }
        if (args[0].equals("set") && args.length == 3 && (args[2].equals("true") || args[2].equals("false"))) {
            TempRules.all().put(rule, Boolean.parseBoolean(args[2]));
        } else if (args[0].equals("reset") && args.length == 2) {
            TempRules.all().put(rule, false);
        } else if (!args[0].equals("get") || args.length != 2) {
            throw wrongUsage();
        }
        Chat.print(rule + " = " + TempRules.get(rule));
    }

    @Override
    public List<String> complete(String[] args) {
        if (args.length == 1) {
            return Arrays.asList("get", "set", "reset", "list");
        }
        if (args.length == 2 && !args[0].equals("list")) {
            return new ArrayList<>(TempRules.all().keySet());
        }
        if (args.length == 3 && args[0].equals("set")) {
            return Arrays.asList("false", "true");
        }
        return Collections.emptyList();
    }
}
