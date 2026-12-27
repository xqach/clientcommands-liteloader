package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.fishing.FishingPredictor;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

public class FishCommand extends ClientCommand {
    private static final String[] LOOT = { "enchanted_book", "bow", "fishing_rod", "name_tag", "saddle", "waterlily",
            "fish", "leather_boots", "leather", "bone", "potion", "string", "bowl", "stick", "dye", "tripwire_hook",
            "rotten_flesh" };

    public FishCommand() {
        super("cfish", "/cfish <item> [enchantment] [min level] | test | off");
    }

    @Override
    public void run(String[] args) {
        if (args.length == 0 || args.length > 3) {
            throw wrongUsage();
        }
        if (args[0].equals("off")) {
            FishingPredictor.enabled = false;
            Chat.print("cfish off");
            return;
        }
        Predicate<ItemStack> wanted = null;
        if (!args[0].equals("test")) {
            Item item = Item.getByNameOrId(args[0]);
            if (item == null) {
                throw new CommandError("Unknown item " + args[0]);
            }
            wanted = stack -> stack.getItem() == item;
            if (args.length > 1) {
                Enchantment enchantment = Enchantment.getEnchantmentByLocation(args[1]);
                if (enchantment == null) {
                    throw new CommandError("Unknown enchantment " + args[1]);
                }
                int level;
                try {
                    level = args.length > 2 ? Integer.parseInt(args[2]) : 1;
                } catch (NumberFormatException e) {
                    throw wrongUsage();
                }
                wanted = wanted.and(stack -> {
                    Integer found = EnchantmentHelper.getEnchantments(stack).get(enchantment);
                    return found != null && found >= level;
                });
            }
        }
        FishingPredictor.wanted = wanted;
        FishingPredictor.enabled = true;
        Chat.print("cfish on. Cast your rod now (cast again if a bobber is already out)");
    }

    @Override
    public List<String> complete(String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(Arrays.asList(LOOT));
            options.add("test");
            options.add("off");
        } else if (args.length == 2) {
            for (Enchantment enchantment : Enchantment.REGISTRY) {
                options.add(Enchantment.REGISTRY.getNameForObject(enchantment).toString().replace("minecraft:", ""));
            }
        }
        return options;
    }
}
