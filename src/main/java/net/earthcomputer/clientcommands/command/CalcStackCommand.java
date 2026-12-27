package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.earthcomputer.clientcommands.Calculator;
import net.earthcomputer.clientcommands.Chat;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

public class CalcStackCommand extends ClientCommand {
    public CalcStackCommand() {
        super("ccalcstack", "/ccalcstack <item> <expression>");
    }

    @Override
    public void run(String[] args) {
        if (args.length < 2) {
            throw wrongUsage();
        }
        Item item = Item.getByNameOrId(args[0]);
        if (item == null) {
            throw new CommandError("Unknown item " + args[0]);
        }
        String expression = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        double result;
        try {
            result = Calculator.evaluate(expression);
        } catch (Calculator.CalcException e) {
            throw new CommandError(e.getMessage());
        }
        if (!(result >= 0 && result <= Integer.MAX_VALUE) || result % 1 != 0) {
            throw new CommandError("The result must be a whole number of items, got " + result);
        }
        int count = (int) result;
        int size = new ItemStack(item).getMaxStackSize();
        int stacks = count / size;
        Chat.print(count + " = " + stacks + " stacks + " + count % size);
        if (stacks >= 27) {
            Chat.print("= " + stacks / 27 + " shulker boxes + " + stacks % 27 + " stacks + " + count % size);
        }
    }

    @Override
    public List<String> complete(String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            for (ResourceLocation name : Item.REGISTRY.getKeys()) {
                options.add(name.toString().replace("minecraft:", ""));
            }
        }
        return options;
    }
}
