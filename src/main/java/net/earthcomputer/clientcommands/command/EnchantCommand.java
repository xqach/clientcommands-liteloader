package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.TempRules;
import net.earthcomputer.clientcommands.cracker.EnchantCracker;
import net.earthcomputer.clientcommands.task.TaskManager;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentData;
import net.minecraft.item.Item;
import net.minecraft.util.ResourceLocation;

public class EnchantCommand extends ClientCommand {
    public EnchantCommand() {
        super("cenchant", "/cenchant <item> <with|without|exactly> <enchantment> <level|min..max> ... [--simulate] [--speed 1-16]");
    }

    @Override
    public void run(String[] args) {
        if (!TempRules.get("enchantingPrediction") && !TempRules.get("tableCracking")) {
            throw new CommandError("Run /ccrackrng first");
        }
        if (args.length == 0) {
            Chat.print(EnchantCracker.status());
            return;
        }
        boolean simulate = false;
        int speed = 1;
        List<String> rest = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--simulate")) {
                simulate = true;
            } else if (args[i].equals("--speed") && i + 1 < args.length && args[i + 1].matches("[1-9]|1[0-6]")) {
                speed = Integer.parseInt(args[++i]);
            } else {
                rest.add(args[i]);
            }
        }
        args = rest.toArray(new String[0]);
        if (args.length < 4 || args.length % 3 != 1) {
            throw wrongUsage();
        }
        if (!simulate && TaskManager.isBusy()) {
            throw new CommandError("A task is already running, use /cabort");
        }
        Item item = Item.getByNameOrId(args[0]);
        if (item == null) {
            throw new CommandError("Unknown item " + args[0]);
        }
        Predicate<List<EnchantmentData>> wanted = list -> true;
        Set<Enchantment> allowed = new HashSet<>();
        boolean exact = false;
        for (int i = 1; i < args.length; i += 3) {
            Enchantment enchantment = Enchantment.getEnchantmentByLocation(args[i + 1]);
            if (enchantment == null) {
                throw new CommandError("Unknown enchantment " + args[i + 1]);
            }
            String[] range = args[i + 2].split("\\.\\.", 2);
            int min;
            int max;
            try {
                min = Integer.parseInt(range[0]);
                max = Integer.parseInt(range[range.length - 1]);
            } catch (NumberFormatException e) {
                throw wrongUsage();
            }
            Predicate<EnchantmentData> one = d -> d.enchantment == enchantment && d.enchantmentLevel >= min
                    && d.enchantmentLevel <= max;
            if (args[i].equals("with") || args[i].equals("exactly")) {
                exact |= args[i].equals("exactly");
                allowed.add(enchantment);
                wanted = wanted.and(list -> list.stream().anyMatch(one));
            } else if (args[i].equals("without")) {
                wanted = wanted.and(list -> list.stream().noneMatch(one));
            } else {
                throw wrongUsage();
            }
        }
        if (exact) {
            wanted = wanted.and(list -> list.stream().allMatch(d -> allowed.contains(d.enchantment)));
        }
        EnchantCracker.manipulate(item, wanted, simulate, speed);
    }

    @Override
    public List<String> complete(String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            for (ResourceLocation name : Item.REGISTRY.getKeys()) {
                options.add(name.toString().replace("minecraft:", ""));
            }
        } else if (args.length % 3 == 2) {
            return Arrays.asList("with", "without", "exactly", "--simulate", "--speed");
        } else if (args.length % 3 == 0) {
            for (Enchantment enchantment : Enchantment.REGISTRY) {
                options.add(Enchantment.REGISTRY.getNameForObject(enchantment).toString().replace("minecraft:", ""));
            }
        }
        return options;
    }
}
