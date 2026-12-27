package net.earthcomputer.clientcommands.command;

import net.earthcomputer.clientcommands.Calculator;
import net.earthcomputer.clientcommands.Chat;

public class CalcCommand extends ClientCommand {
    public CalcCommand() {
        super("ccalc", "/ccalc <expression>");
    }

    @Override
    public void run(String[] args) {
        if (args.length == 0) {
            throw wrongUsage();
        }
        try {
            Chat.print(Calculator.run(String.join(" ", args)));
        } catch (Calculator.CalcException e) {
            throw new CommandError(e.getMessage());
        }
    }
}
