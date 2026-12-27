package net.earthcomputer.clientcommands;

import java.util.Map;
import java.util.TreeMap;

/** Boolean settings that last until you leave the world. */
public final class TempRules {
    private static final Map<String, Boolean> RULES = new TreeMap<>();

    static {
        reset();
    }

    public static void reset() {
        RULES.put("enchantingPrediction", false);
        RULES.put("ghostBlockFix", false);
        RULES.put("tableCracking", false);
    }

    public static Map<String, Boolean> all() {
        return RULES;
    }

    public static boolean get(String name) {
        return RULES.get(name);
    }
}
