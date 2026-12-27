package net.earthcomputer.clientcommands.fishing;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Items;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.network.play.server.SPacketSoundEffect;
import net.minecraft.network.play.server.SPacketSpawnObject;
import net.minecraft.world.storage.loot.LootContext;
import net.minecraft.world.storage.loot.LootTableList;
import net.minecraft.world.storage.loot.LootTableManager;

/** /cfish: predicts the loot at each tick of a bite and reels in at the tick with the wanted item. */
public final class FishingPredictor {
    public static volatile boolean enabled;

    private static volatile long uuidState = -1;
    private static volatile Float bitePitch;
    private static List<ItemStack> predicted;
    private static double x, y, z;
    private static int sinceReel = -1;

    /** What to reel in for; null means only predict. */
    public static Predicate<ItemStack> wanted;
    /** Extra milliseconds taken off the wait, corrected after each automatic catch. */
    public static int offset;
    private static volatile long biteTime;
    private static int targetTick = -1;
    private static int reelId;
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "cfish timer");
        thread.setDaemon(true);
        return thread;
    });

    /** Both packet methods may run on the network thread and may be called twice. */
    public static void onSpawnObject(SPacketSpawnObject packet) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (enabled && player != null && packet.getType() == 90 && packet.getData() == player.getEntityId()) {
            uuidState = FishRandom.crack(packet.getUniqueId());
        }
    }

    public static void onSound(SPacketSoundEffect packet) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (enabled && player != null && packet.getSound() == SoundEvents.ENTITY_BOBBER_SPLASH
                && player.fishEntity != null && Math.abs(packet.getX() - player.fishEntity.posX) < 2
                && Math.abs(packet.getZ() - player.fishEntity.posZ) < 2) {
            // the packet can be seen twice; keep the time it first arrived
            if (System.nanoTime() - biteTime > 500_000_000L) {
                biteTime = System.nanoTime();
                bitePitch = packet.getPitch();
            }
        }
    }

    public static void tick(Minecraft mc) {
        if (!enabled || mc.player == null) {
            predicted = null;
            targetTick = -1;
            reelId++;
            bitePitch = null;
            sinceReel = -1;
            return;
        }
        Float pitch = bitePitch;
        if (pitch != null) {
            bitePitch = null;
            predict(mc, pitch);
        }
        if (predicted == null) {
            return;
        }
        if (mc.player.fishEntity != null) {
            x = mc.player.fishEntity.posX;
            y = mc.player.fishEntity.posY;
            z = mc.player.fishEntity.posZ;
        } else {
            check(mc);
        }
    }

    private static void predict(Minecraft mc, float pitch) {
        if (uuidState < 0) {
            Chat.error("cfish: the bobber was not cracked, cast again");
            return;
        }
        // look for the two nextFloat() calls that made this sound pitch
        long state = uuidState;
        for (int i = 0; i < 100000; i++) {
            long one = FishRandom.advance(state);
            long two = FishRandom.advance(one);
            float a = (int) (one >>> 24) / (float) (1 << 24);
            float b = (int) (two >>> 24) / (float) (1 << 24);
            if (Math.abs(1.0F + (a - b) * 0.4F - pitch) < 1e-7F) {
                simulate(mc, two, i);
                return;
            }
            state = one;
        }
        Chat.error("cfish: no match for sound pitch " + pitch);
    }

    private static void simulate(Minecraft mc, long state, int index) {
        Random rand = new Random();
        rand.setSeed(state ^ 0x5deece66dL);
        int window = 20 + rand.nextInt(21);
        state = FishRandom.advance(state);
        float luck = EnchantmentHelper.getFishingLuckBonus(mc.player.getHeldItemMainhand()) + mc.player.getLuck();
        LootTableManager tables = new LootTableManager(null);
        LootContext context = new LootContext(luck, null, tables, null, null, null);
        predicted = new ArrayList<>();
        targetTick = -1;
        sinceReel = -1;
        for (int tick = 0; tick < window; tick++) {
            rand.setSeed(state ^ 0x5deece66dL);
            List<ItemStack> loot = tables.getLootTableFromLocation(LootTableList.GAMEPLAY_FISHING)
                    .generateLootForPools(rand, context);
            ItemStack stack = loot.isEmpty() ? ItemStack.EMPTY : loot.get(0);
            predicted.add(stack);
            if (wanted == null && (stack.getItem() == Items.ENCHANTED_BOOK || stack.isItemEnchanted())) {
                Chat.print("  tick " + tick + ": " + describe(stack));
            }
            // every tick of a bite uses five floats
            for (int i = 0; i < 5; i++) {
                state = FishRandom.advance(state);
            }
        }
        if (wanted == null) {
            Chat.print("cfish: bite, " + window + " ticks. Reel in when you like");
        } else {
            schedule(mc);
        }
    }

    private static void schedule(Minecraft mc) {
        NetworkPlayerInfo info = mc.player.connection.getPlayerInfo(mc.player.getUniqueID());
        int ping = mc.isSingleplayer() || info == null ? 0 : info.getResponseTime();
        // aim at the middle of the server tick, preferring a tick whose neighbours are wanted too
        int best = -1;
        int bestScore = 0;
        for (int tick = 1; tick < predicted.size(); tick++) {
            if (tick * 50 + 25 - ping - offset < 20 || !wanted.test(predicted.get(tick))) {
                continue;
            }
            int score = 1 + (wanted.test(predicted.get(tick - 1)) ? 1 : 0)
                    + (tick + 1 < predicted.size() && wanted.test(predicted.get(tick + 1)) ? 1 : 0);
            if (score > bestScore) {
                best = tick;
                bestScore = score;
            }
        }
        if (best < 0) {
            Chat.print("cfish: not in this bite, waiting for the next one");
            predicted = null;
            return;
        }
        targetTick = best;
        Chat.print("cfish: reeling at tick " + best + ": " + describe(predicted.get(best)));
        long wait = (best * 50 + 25 - ping - offset) * 1_000_000L - (System.nanoTime() - biteTime);
        int id = ++reelId;
        TIMER.schedule(() -> mc.addScheduledTask(() -> {
            if (id == reelId && enabled && mc.player != null && mc.player.fishEntity != null
                    && mc.player.getHeldItemMainhand().getItem() == Items.FISHING_ROD) {
                mc.playerController.processRightClick(mc.player, mc.world, EnumHand.MAIN_HAND);
                mc.player.swingArm(EnumHand.MAIN_HAND);
            }
        }), Math.max(0, wait), TimeUnit.NANOSECONDS);
    }

    private static void check(Minecraft mc) {
        if (++sinceReel > 40) {
            Chat.error("cfish: saw no item after reeling in");
            predicted = null;
            sinceReel = -1;
            return;
        }
        for (EntityItem item : mc.world.getEntities(EntityItem.class, e -> e.getDistanceSq(x, y, z) < 9)) {
            ItemStack got = item.getItem();
            if (item.ticksExisted > 10 || got.isEmpty()) {
                continue;
            }
            String ticks = "";
            for (int i = 0; i < predicted.size(); i++) {
                if (ItemStack.areItemStacksEqual(predicted.get(i), got)) {
                    ticks += " " + i;
                }
            }
            Chat.print("cfish: caught " + describe(got) + (ticks.isEmpty() ? ", NOT predicted" : ", matches tick" + ticks));
            if (targetTick >= 0) {
                correct(got);
                targetTick = -1;
            }
            predicted = null;
            sinceReel = -1;
            return;
        }
    }

    /** Compares the catch with the target and adjusts the timing for next time. */
    private static void correct(ItemStack got) {
        if (ItemStack.areItemStacksEqual(predicted.get(targetTick), got)) {
            Chat.print("cfish: \u00a7ahit!");
            return;
        }
        int matches = 0;
        int nearest = 0;
        for (int i = 0; i < predicted.size(); i++) {
            if (ItemStack.areItemStacksEqual(predicted.get(i), got)) {
                if (matches++ == 0 || Math.abs(i - targetTick) < Math.abs(nearest - targetTick)) {
                    nearest = i;
                }
            }
        }
        // common catches match many ticks and say nothing about the timing
        if (matches > 0 && matches <= 4) {
            offset += (nearest - targetTick) * 25;
            Chat.print("cfish: missed by " + (nearest - targetTick) + " ticks, offset now " + offset + " ms");
        } else {
            Chat.print("cfish: missed");
        }
    }

    private static String describe(ItemStack stack) {
        StringBuilder text = new StringBuilder(stack.getDisplayName());
        if (stack.isItemDamaged()) {
            text.append(" (damage ").append(stack.getItemDamage()).append(')');
        }
        EnchantmentHelper.getEnchantments(stack).forEach(
                (enchantment, level) -> text.append(", ").append(enchantment.getTranslatedName(level)));
        return text.toString();
    }
}
