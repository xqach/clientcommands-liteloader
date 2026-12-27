package net.earthcomputer.clientcommands.command;

import net.earthcomputer.clientcommands.TempRules;
import net.earthcomputer.clientcommands.cracker.EnchantCracker;
import net.earthcomputer.clientcommands.task.TaskManager;

public class CrackRngCommand extends ClientCommand {
    public CrackRngCommand() {
        super("ccrackrng", "/ccrackrng");
    }

    @Override
    public void run(String[] args) {
        if (TaskManager.isBusy()) {
            throw new CommandError("A task is already running, use /cabort");
        }
        TempRules.all().put("enchantingPrediction", true);
        EnchantCracker.crackByThrowing();
    }
}
