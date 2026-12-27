package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.fishing.FishingCracker;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.init.Items;
import net.minecraft.item.Item;

public class FishCommand extends ClientCommand {
    private static final String[] SUBCOMMANDS = {
            "add", "add-goal", "add-enchanted-goal",
            "list", "list-goals",
            "remove", "remove-goal",
            "clear", "mode", "requireblock", "status", "offset", "test", "off"
    };
    private static final String[] MODES = { "off", "manual", "afk", "test" };
    private static final String[] ON_OFF = { "on", "off" };
    private static final String[] LOOT = {
            "enchanted_book", "bow", "fishing_rod", "name_tag", "saddle", "waterlily",
            "fish", "fish:0", "fish:1", "fish:2", "fish:3",
            "leather_boots", "leather", "bone", "potion", "string", "bowl", "stick",
            "dye", "tripwire_hook", "rotten_flesh"
    };

    public FishCommand() {
        super("cfish", "/cfish add <item[:meta]> [enchant [minLvl] | !curses | !enchant]... | list | remove <#> | clear | mode <off|manual|afk|test> | requireblock [on|off] | status | offset [ms|reset] | off");
    }

    @Override
    public void run(String[] args) {
        if (args.length == 0) {
            throw wrongUsage();
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "off":
                FishingCracker.setMode(FishingCracker.Mode.OFF);
                Chat.print("cfish: off");
                return;

            case "test":
                FishingCracker.setMode(FishingCracker.Mode.TEST);
                Chat.print("cfish: test mode enabled. Cast your rod to simulate and verify bite predictions.");
                return;

            case "status":
                Chat.print(FishingCracker.getStatusSummary());
                return;

            case "requireblock":
                if (args.length == 1) {
                    Chat.print("cfish: requireblock is " + (FishingCracker.requireUnderBlock ? "on" : "off"));
                    return;
                }
                if (args.length == 2) {
                    if (args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("true")) {
                        FishingCracker.requireUnderBlock = true;
                        Chat.print("cfish: requireblock on (bobber must be trapped under a lily pad or block)");
                        return;
                    }
                    if (args[1].equalsIgnoreCase("off") || args[1].equalsIgnoreCase("false")) {
                        FishingCracker.requireUnderBlock = false;
                        Chat.print("cfish: requireblock off (bobber allowed in open water)");
                        return;
                    }
                }
                throw new CommandError("Usage: /cfish requireblock [on|off]");

            case "mode":
                if (args.length != 2) {
                    throw new CommandError("Usage: /cfish mode <off|manual|afk|test>");
                }
                FishingCracker.Mode newMode;
                try {
                    newMode = FishingCracker.Mode.valueOf(args[1].toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    throw new CommandError("Unknown mode " + args[1] + " (use off, manual, afk, or test)");
                }
                FishingCracker.setMode(newMode);
                Chat.print("cfish: mode set to " + newMode.name().toLowerCase(Locale.ROOT)
                        + (newMode != FishingCracker.Mode.OFF && newMode != FishingCracker.Mode.TEST && FishingCracker.goals.isEmpty()
                                ? " (add a goal with /cfish add <item>)" : ""));
                return;

            case "list":
            case "list-goals":
                if (FishingCracker.goals.isEmpty()) {
                    Chat.error("cfish: no goals set (use /cfish add <item> [enchant [minLvl] | !curses | !enchant]...)");
                } else {
                    Chat.print("cfish: " + FishingCracker.goals.size() + " goal(s) (mode: "
                            + FishingCracker.mode.name().toLowerCase(Locale.ROOT) + "):");
                    for (int i = 0; i < FishingCracker.goals.size(); i++) {
                        Chat.print("  " + (i + 1) + ": " + FishingCracker.goals.get(i).description);
                    }
                }
                return;

            case "remove":
            case "remove-goal":
                if (args.length != 2) {
                    throw new CommandError("Usage: /cfish remove <index>");
                }
                int index;
                try {
                    index = Integer.parseInt(args[1]);
                } catch (NumberFormatException e) {
                    throw new CommandError("Invalid goal index: " + args[1]);
                }
                if (index < 1 || index > FishingCracker.goals.size()) {
                    throw new CommandError("Goal index out of range (1-" + FishingCracker.goals.size() + ")");
                }
                FishingCracker.Goal removed = FishingCracker.goals.remove(index - 1);
                Chat.print("cfish: removed goal " + index + " (" + removed.description + ")");
                return;

            case "clear":
                FishingCracker.goals.clear();
                Chat.print("cfish: cleared all goals");
                return;

            case "offset":
                if (args.length == 1) {
                    Chat.print("cfish: timing offset = " + FishingCracker.getMagicMillisecondsCorrection()
                            + "ms (mspt=" + FishingCracker.getServerMspt() + "ms, ping=" + FishingCracker.getLocalPing() + "ms)");
                    return;
                }
                if (args.length == 2 && args[1].equalsIgnoreCase("reset")) {
                    FishingCracker.resetCalibration();
                    Chat.print("cfish: timing calibration reset (auto from ping=" + FishingCracker.getLocalPing() + "ms)");
                    return;
                }
                if (args.length == 2) {
                    try {
                        int ms = Integer.parseInt(args[1]);
                        FishingCracker.setMagicMillisecondsCorrection(ms);
                        Chat.print("cfish: timing offset set to " + ms + "ms (EM history cleared)");
                        return;
                    } catch (NumberFormatException e) {
                        throw new CommandError("Usage: /cfish offset [ms|reset]");
                    }
                }
                throw new CommandError("Usage: /cfish offset [ms|reset]");

            case "add":
            case "add-goal":
            case "add-enchanted-goal":
                if (args.length < 2) {
                    throw new CommandError("Usage: /cfish add <item[:meta]> [enchantment [minLevel] | !curses | !enchantment]...");
                }
                addGoalFromArgs(Arrays.copyOfRange(args, 1, args.length));
                return;

            default:
                // Backwards-compatible shorthand: /cfish <item[:meta]> [enchantment [minLevel] | !curses | !enchantment]...
                addGoalFromArgs(args);
        }
    }

    private static void addGoalFromArgs(String[] spec) {
        String itemSpec = spec[0];
        int metadata = -1;
        String itemName = itemSpec;
        int colon = itemSpec.lastIndexOf(':');
        // Handle minecraft:fish:1 or fish:1 (avoid splitting "minecraft:fish" as metadata)
        if (colon > 0 && colon < itemSpec.length() - 1) {
            String suffix = itemSpec.substring(colon + 1);
            try {
                metadata = Integer.parseInt(suffix);
                itemName = itemSpec.substring(0, colon);
            } catch (NumberFormatException ignored) {
                // Not a metadata suffix (e.g., "minecraft:enchanted_book")
            }
        }

        Item item = Item.getByNameOrId(itemName);
        if (item == null) {
            throw new CommandError("Unknown item: " + itemSpec);
        }

        Map<Enchantment, Integer> enchants = new LinkedHashMap<>();
        Set<Enchantment> excluded = new LinkedHashSet<>();
        boolean excludeCurses = false;

        int i = 1;
        while (i < spec.length) {
            String token = spec[i];
            if (token.startsWith("!")) {
                String name = token.substring(1);
                if (name.equalsIgnoreCase("curse") || name.equalsIgnoreCase("curses")) {
                    excludeCurses = true;
                    i++;
                    continue;
                }
                Enchantment forbidden = Enchantment.getEnchantmentByLocation(name);
                if (forbidden == null) {
                    throw new CommandError("Unknown excluded enchantment: " + token);
                }
                excluded.add(forbidden);
                i++;
                continue;
            }

            Enchantment ench = Enchantment.getEnchantmentByLocation(token);
            if (ench == null) {
                throw new CommandError("Unknown enchantment: " + token);
            }
            int level = 1;
            if (i + 1 < spec.length) {
                try {
                    level = Integer.parseInt(spec[i + 1]);
                    i += 2;
                } catch (NumberFormatException e) {
                    i += 1;
                }
            } else {
                i += 1;
            }
            if (level < 0) {
                throw new CommandError("Enchantment level must be >= 0 (use 0 or !enchant to exclude)");
            }
            if (level == 0) {
                excluded.add(ench);
            } else {
                enchants.put(ench, level);
            }
        }

        if (item == Items.BOOK && (!enchants.isEmpty() || !excluded.isEmpty() || excludeCurses)) {
            item = Items.ENCHANTED_BOOK;
        }

        StringBuilder desc = new StringBuilder(itemSpec);
        for (Map.Entry<Enchantment, Integer> entry : enchants.entrySet()) {
            desc.append(" ").append(entry.getKey().getTranslatedName(entry.getValue()));
        }
        if (excludeCurses) {
            desc.append(" !curses");
        }
        for (Enchantment forbidden : excluded) {
            String enchId = Enchantment.REGISTRY.getNameForObject(forbidden) != null
                    ? Enchantment.REGISTRY.getNameForObject(forbidden).toString().replace("minecraft:", "")
                    : forbidden.getName();
            desc.append(" !").append(enchId);
        }

        FishingCracker.Goal goal = new FishingCracker.Goal(item, metadata, enchants, excluded, excludeCurses, desc.toString());
        if (!goal.isPossibleFishingLoot()) {
            Chat.print("\u00a7ecfish: warning - '" + desc + "' does not appear in vanilla 1.12.2 fishing loot");
        }
        FishingCracker.goals.add(goal);

        if (!FishingCracker.mode.isEnabled() || FishingCracker.mode == FishingCracker.Mode.TEST) {
            FishingCracker.setMode(FishingCracker.Mode.MANUAL);
            Chat.print("\u00a7acfish: added goal #" + FishingCracker.goals.size() + " (" + desc
                    + ") and enabled manual mode. Cast your rod! (Use /cfish mode afk for auto-rethrow)");
        } else {
            Chat.print("\u00a7acfish: added goal #" + FishingCracker.goals.size() + " (" + desc + ")");
        }
    }

    @Override
    public List<String> complete(String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(Arrays.asList(SUBCOMMANDS));
            options.addAll(Arrays.asList(LOOT));
            return options;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String current = args[args.length - 1];
        if (sub.equals("mode") && args.length == 2) {
            options.addAll(Arrays.asList(MODES));
        } else if (sub.equals("requireblock") && args.length == 2) {
            options.addAll(Arrays.asList(ON_OFF));
        } else if (sub.equals("offset") && args.length == 2) {
            options.add("reset");
        } else if ((sub.equals("remove") || sub.equals("remove-goal")) && args.length == 2) {
            for (int i = 1; i <= FishingCracker.goals.size(); i++) {
                options.add(Integer.toString(i));
            }
        } else if (sub.equals("add") || sub.equals("add-goal") || sub.equals("add-enchanted-goal")) {
            if (args.length == 2) {
                options.addAll(Arrays.asList(LOOT));
            } else {
                addEnchantmentCompletions(options, current);
            }
        } else if (args.length >= 2) {
            addEnchantmentCompletions(options, current);
        }
        return options;
    }

    private static void addEnchantmentCompletions(List<String> options, String current) {
        if (current.startsWith("!")) {
            options.add("!curses");
            for (Enchantment enchantment : Enchantment.REGISTRY) {
                options.add("!" + Enchantment.REGISTRY.getNameForObject(enchantment).toString().replace("minecraft:", ""));
            }
        } else {
            options.add("!curses");
            options.add("!vanishing_curse");
            options.add("!binding_curse");
            for (Enchantment enchantment : Enchantment.REGISTRY) {
                options.add(Enchantment.REGISTRY.getNameForObject(enchantment).toString().replace("minecraft:", ""));
            }
        }
    }
}
