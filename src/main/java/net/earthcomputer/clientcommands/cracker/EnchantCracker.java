package net.earthcomputer.clientcommands.cracker;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.TempRules;
import net.earthcomputer.clientcommands.command.CommandError;
import net.earthcomputer.clientcommands.task.LongTask;
import net.earthcomputer.clientcommands.task.TaskManager;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiRepair;
import net.minecraft.enchantment.EnchantmentData;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.init.Blocks;
import net.minecraft.init.Enchantments;
import net.minecraft.init.Items;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.ContainerEnchantment;
import net.minecraft.inventory.Slot;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CPacketPlayer;
import net.minecraft.network.play.server.SPacketSpawnObject;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.World;

/**
 * LiteLoader port of Earthcomputer's enchantment cracker. It reads the game state
 * once per tick instead of listening to Forge events.
 *
 * 1. Brute force the enchantment (XP) seed from what the table shows.
 * 2. Consecutive XP seeds are consecutive nextInt() results of the player's RNG.
 * 3. Each thrown item advances that RNG by 4, which changes the next XP seed.
 */
public final class EnchantCracker {
    private static final long MULTIPLIER = 0x5deece66dL;
    private static final long ADDEND = 0xbL;
    private static final long MASK = (1L << 48) - 1;

    private enum State {
        UNCRACKED, CRACKING_XP_SEED, CRACKED_XP_SEED, CRACKING, CRACKED
    }

    private static State state = State.UNCRACKED;
    private static final Set<Integer> xpSeeds = new HashSet<>(1 << 20);
    private static final Set<Long> playerSeeds = new HashSet<>();
    private static boolean onFirstXpSeed = true;
    private static long playerSeed;
    private static int xpSeed;

    // what the open enchantment table showed
    private static int windowId = -1;
    private static Item tableItem;
    private static boolean tableWasEnchanted;
    private static int[] lastReading;
    private static int[] staleReading;
    private static int stableTicks;
    private static boolean processed;
    private static int enchantCount;

    private static int expectedThrows;
    private static final Set<Integer> seenItems = new HashSet<>();
    // held item and four armour pieces, as they were last tick
    private static final Item[] wornItem = new Item[5];
    private static final int[] wornDamage = new int[5];
    private static int heldSlot = -1;
    private static boolean xpSeedKnown;

    private static final int CRACK_THROWS = 6;
    private static volatile boolean collecting;
    private static final Map<Integer, SPacketSpawnObject> spawns = new LinkedHashMap<>();

    public static String status() {
        String text = "Crack state: " + state;
        if (state == State.CRACKING_XP_SEED) {
            text += " (" + xpSeeds.size() + " XP seeds left)";
        }
        return text;
    }

    public static void reset() {
        state = State.UNCRACKED;
        onFirstXpSeed = true;
        xpSeeds.clear();
        playerSeeds.clear();
        expectedThrows = 0;
        heldSlot = -1;
    }

    public static void reset(String reason) {
        if (state != State.UNCRACKED) {
            Chat.error("Cracker reset: " + reason + (TempRules.get("tableCracking") ? "" : ". Run /ccrackrng again"));
            TaskManager.abortTasks();
        }
        reset();
    }

    public static void tick(Minecraft mc) {
        if (!TempRules.get("enchantingPrediction") && !TempRules.get("tableCracking")) {
            if (state != State.UNCRACKED) {
                reset();
            }
            return;
        }
        checkRngUse(mc);
        checkTable(mc);
    }

    /** Resets when the server has probably used the player's RNG for something else. */
    private static void checkRngUse(Minecraft mc) {
        EntityPlayerSP player = mc.player;
        for (EntityItem item : mc.world.getEntitiesWithinAABB(EntityItem.class,
                player.getEntityBoundingBox().grow(1.0))) {
            if (seenItems.add(item.getEntityId()) && item.ticksExisted < 3) {
                if (expectedThrows > 0) {
                    expectedThrows--;
                } else {
                    reset("an item was dropped next to you");
                }
            }
        }
        if (tookDamage(player)) {
            reset("an item took damage");
        }

        if (player.isSprinting()) {
            reset("sprinting");
        } else if (player.isWet()) {
            reset("water or rain");
        } else if (player.hurtTime > 0) {
            reset("you took damage");
        } else if (!player.getActivePotionEffects().isEmpty()) {
            reset("potion effect");
        } else if (player.isHandActive() && player.getActiveItemStack().getItemUseAction() == EnumAction.EAT) {
            reset("eating");
        } else if (player.isInsideOfMaterial(Material.WATER)) {
            reset("underwater");
        } else if (EnchantmentHelper.hasFrostWalkerEnchantment(player)) {
            reset("frost walker");
        } else if (!EnchantmentHelper.getEnchantedItem(Enchantments.MENDING, player).isEmpty() && !mc.world
                .getEntitiesWithinAABB(EntityXPOrb.class, player.getEntityBoundingBox()).isEmpty()) {
            reset("mending");
        } else if (mc.currentScreen instanceof GuiRepair) {
            reset("anvil");
        }
    }

    /** Switching to another item is not damage: only the same item in the same place counts. */
    private static boolean tookDamage(EntityPlayerSP player) {
        boolean damaged = false;
        boolean sameSlot = player.inventory.currentItem == heldSlot;
        for (int i = 0; i < 5; i++) {
            ItemStack stack = i == 0 ? player.getHeldItemMainhand() : player.inventory.armorInventory.get(i - 1);
            Item item = stack.getItem();
            int damage = stack.isItemStackDamageable() ? stack.getItemDamage() : 0;
            if (heldSlot >= 0 && (i > 0 || sameSlot) && item == wornItem[i] && damage > wornDamage[i]) {
                damaged = true;
            }
            wornItem[i] = item;
            wornDamage[i] = damage;
        }
        heldSlot = player.inventory.currentItem;
        return damaged;
    }

    private static void checkTable(Minecraft mc) {
        if (!(mc.player.openContainer instanceof ContainerEnchantment)) {
            windowId = -1;
            return;
        }
        ContainerEnchantment table = (ContainerEnchantment) mc.player.openContainer;
        if (table.windowId != windowId) {
            windowId = table.windowId;
            tableItem = null;
            lastReading = staleReading = null;
        }
        ItemStack stack = table.tableInventory.getStackInSlot(0);
        Item item = stack.isEmpty() ? null : stack.getItem();
        boolean enchanted = item != null && (stack.isItemEnchanted() || item == Items.ENCHANTED_BOOK);
        boolean justEnchanted = enchanted && !tableWasEnchanted
                && (item == tableItem || (tableItem == Items.BOOK && item == Items.ENCHANTED_BOOK));
        if (justEnchanted) {
            onEnchanted();
        }
        if (item != tableItem || enchanted != tableWasEnchanted) {
            // the numbers on screen may still belong to the previous item
            staleReading = lastReading;
            processed = false;
            stableTicks = 0;
        }
        tableItem = item;
        tableWasEnchanted = enchanted;

        int[] reading = new int[10];
        for (int i = 0; i < 3; i++) {
            reading[i] = table.enchantLevels[i];
            reading[3 + i] = table.enchantClue[i];
            reading[6 + i] = table.worldClue[i];
        }
        reading[9] = table.xpSeed;
        if (!Arrays.equals(reading, lastReading)) {
            lastReading = reading;
            processed = false;
            stableTicks = 0;
            return;
        }
        if (processed || ++stableTicks < 10) {
            return;
        }
        processed = true;
        if (item == null || enchanted || !stack.isItemEnchantable() || Arrays.equals(reading, staleReading)
                || (reading[0] == 0 && reading[1] == 0 && reading[2] == 0)) {
            return;
        }
        RayTraceResult hit = mc.objectMouseOver;
        if (TempRules.get("tableCracking") && hit != null && hit.typeOfHit == RayTraceResult.Type.BLOCK
                && mc.world.getBlockState(hit.getBlockPos()).getBlock() == Blocks.ENCHANTING_TABLE) {
            addXpSeedInfo(mc.world, hit.getBlockPos(), table, stack);
        }
    }

    private static void onEnchanted() {
        enchantCount++;
        if (state == State.CRACKED) {
            xpSeed = nextPlayerInt();
            xpSeedKnown = true;
        } else if (state == State.CRACKED_XP_SEED) {
            xpSeeds.clear();
            state = State.CRACKING;
        } else {
            reset();
            onFirstXpSeed = false;
        }
    }

    private static void addXpSeedInfo(World world, BlockPos pos, ContainerEnchantment table, ItemStack stack) {
        if (state == State.CRACKED || state == State.CRACKED_XP_SEED) {
            return;
        }
        if (state != State.CRACKING_XP_SEED) {
            state = State.CRACKING_XP_SEED;
            xpSeeds.clear();
            // the server tells us 12 bits of the seed
            int known = table.xpSeed & 0x0000fff0;
            for (int high = 0; high < 65536; high++) {
                for (int low = 0; low < 16; low++) {
                    xpSeeds.add((high << 16) | known | low);
                }
            }
        }
        int power = bookshelves(world, pos);
        Random rand = new Random();
        Iterator<Integer> it = xpSeeds.iterator();
        seeds: while (it.hasNext()) {
            int seed = it.next();
            rand.setSeed(seed);
            for (int slot = 0; slot < 3; slot++) {
                if (level(rand, slot, power, stack) != table.enchantLevels[slot]) {
                    it.remove();
                    continue seeds;
                }
            }
            for (int slot = 0; slot < 3; slot++) {
                if (table.enchantLevels[slot] > 0) {
                    List<EnchantmentData> list = enchantments(rand, seed, stack, slot, table.enchantLevels[slot]);
                    boolean matches;
                    if (list.isEmpty()) {
                        matches = table.enchantClue[slot] == -1;
                    } else {
                        EnchantmentData clue = list.get(rand.nextInt(list.size()));
                        matches = net.minecraft.enchantment.Enchantment
                                .getEnchantmentID(clue.enchantment) == table.enchantClue[slot]
                                && clue.enchantmentLevel == table.worldClue[slot];
                    }
                    if (!matches) {
                        it.remove();
                        continue seeds;
                    }
                }
            }
        }

        if (xpSeeds.isEmpty()) {
            reset("the numbers did not match any seed, start again");
        } else if (xpSeeds.size() == 1) {
            xpSeed = xpSeeds.iterator().next();
            state = State.CRACKED_XP_SEED;
            if (!onFirstXpSeed) {
                addPlayerSeedInfo(xpSeed);
            }
            onFirstXpSeed = false;
            Chat.print(state == State.CRACKED ? "\u00a7aFully cracked! Use /cenchant now"
                    : "XP seed cracked. Enchant the item, then insert another one");
        } else {
            Chat.print(xpSeeds.size() + " XP seeds left, insert a different item");
        }
    }

    private static void addPlayerSeedInfo(int seed) {
        long high = ((long) seed << 16) & 0x0000ffffffff0000L;
        if (playerSeeds.isEmpty()) {
            for (int low = 0; low < 65536; low++) {
                playerSeeds.add(high | low);
            }
            return;
        }
        Set<Long> next = new HashSet<>();
        for (long old : playerSeeds) {
            long candidate = (old * MULTIPLIER + ADDEND) & MASK;
            if ((candidate & 0x0000ffffffff0000L) == high) {
                next.add(candidate);
            }
        }
        playerSeeds.clear();
        playerSeeds.addAll(next);
        if (playerSeeds.isEmpty()) {
            reset("player RNG did not match, start again");
        } else if (playerSeeds.size() == 1) {
            playerSeed = playerSeeds.iterator().next();
            playerSeeds.clear();
            state = State.CRACKED;
            xpSeedKnown = true;
        }
    }

    private static int nextPlayerInt() {
        playerSeed = (playerSeed * MULTIPLIER + ADDEND) & MASK;
        return (int) (playerSeed >>> 16);
    }

    /** Called for every object the server spawns, possibly from the network thread. */
    public static void onSpawnObject(SPacketSpawnObject packet) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (!collecting || player == null || packet.getType() != 2) {
            return;
        }
        if (Math.abs(packet.getX() - player.posX) < 0.1 && Math.abs(packet.getZ() - player.posZ) < 0.1
                && Math.abs(packet.getY() - (player.posY + 1.32)) < 0.2) {
            synchronized (spawns) {
                spawns.put(packet.getEntityID(), packet);
            }
        }
    }

    private static void checkCanThrow(EntityPlayerSP player) {
        if (!player.onGround || player.openContainer != player.inventoryContainer) {
            throw new CommandError("Stand on the ground with no container open");
        }
    }

    private static int countThrowable(EntityPlayerSP player) {
        int available = 0;
        for (Slot s : player.inventoryContainer.inventorySlots) {
            if (throwable(s)) {
                available += s.getStack().getCount();
            }
        }
        return available;
    }

    private static boolean throwOne(EntityPlayerSP player) {
        for (Slot s : player.inventoryContainer.inventorySlots) {
            if (throwable(s)) {
                expectedThrows++;
                Minecraft.getMinecraft().playerController.windowClick(player.inventoryContainer.windowId,
                        s.slotNumber, 0, ClickType.THROW, player);
                return true;
            }
        }
        return false;
    }

    private static float lookDown(EntityPlayerSP player) {
        float yaw = MathHelper.wrapDegrees(player.rotationYaw);
        player.rotationYaw = yaw;
        player.rotationPitch = 90;
        player.connection.sendPacket(new CPacketPlayer.Rotation(yaw, 90, player.onGround));
        return yaw;
    }

    /** Cracks the player's RNG by throwing a few items and reading their velocities. */
    public static void crackByThrowing() {
        final EntityPlayerSP player = Minecraft.getMinecraft().player;
        checkCanThrow(player);
        if (countThrowable(player) < CRACK_THROWS) {
            throw new CommandError("You need " + CRACK_THROWS + " junk items");
        }
        reset();
        TaskManager.addLongTask(new LongTask() {
            private int ticks;
            private int thrown;
            private int settled;
            private float yaw;

            @Override
            public void start() {
                synchronized (spawns) {
                    spawns.clear();
                }
                collecting = true;
                yaw = lookDown(player);
                Chat.print("Throwing " + CRACK_THROWS + " items, don't move or touch the mouse");
            }

            @Override
            protected void taskTick() {
                ticks++;
                player.rotationYaw = yaw;
                player.rotationPitch = 90;
                if (thrown < CRACK_THROWS) {
                    if (ticks % 3 == 0) {
                        if (!throwOne(player)) {
                            Chat.error("Ran out of items");
                            setFinished();
                        }
                        thrown++;
                    }
                    return;
                }
                int received;
                synchronized (spawns) {
                    received = spawns.size();
                }
                if (received >= CRACK_THROWS && ++settled >= 10) {
                    finishCrack(yaw);
                    setFinished();
                }
            }

            @Override
            public void cleanup() {
                collecting = false;
            }

            @Override
            protected int getTimeout() {
                return 200;
            }
        });
    }

    private static void finishCrack(float yaw) {
        // the same float maths as EntityPlayer.dropItem on the server
        float pitch = 90 * 0.017453292F;
        float turn = yaw * 0.017453292F;
        double baseX = -MathHelper.sin(turn) * MathHelper.cos(pitch) * 0.3F;
        double baseY = -MathHelper.sin(pitch) * 0.3F + 0.1F;
        double baseZ = MathHelper.cos(turn) * MathHelper.cos(pitch) * 0.3F;
        List<SeedSolver.Throw> throwList = new ArrayList<>();
        synchronized (spawns) {
            for (SPacketSpawnObject p : spawns.values()) {
                throwList.add(new SeedSolver.Throw(p.getSpeedX(), p.getSpeedY(), p.getSpeedZ(), baseX, baseY, baseZ));
            }
        }
        Long found = throwList.size() == CRACK_THROWS ? SeedSolver.solve(throwList) : null;
        if (found == null) {
            Chat.error("Could not crack the RNG (" + throwList.size() + " throws seen), try again");
            return;
        }
        playerSeed = found;
        state = State.CRACKED;
        xpSeedKnown = false;
        Chat.print("\u00a7aPlayer RNG cracked! Use /cenchant now");
    }

    public static void manipulate(Item item, Predicate<List<EnchantmentData>> wanted, boolean simulate, int speed) {
        if (state != State.CRACKED) {
            throw new CommandError("Not cracked yet. " + status());
        }
        final EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (!simulate) {
            checkCanThrow(player);
        }

        ItemStack stack = new ItemStack(item);
        long seed = playerSeed;
        int throwCount = -2; // -1 means no dummy enchantment is needed
        int shelves = 0;
        int slot = 0;
        List<EnchantmentData> result = null;
        Random rand = new Random();
        search: for (int i = xpSeedKnown ? -1 : 0; i < 2500; i++) {
            int candidate = i == -1 ? xpSeed : (int) (((seed * MULTIPLIER + ADDEND) & MASK) >>> 16);
            for (shelves = 0; shelves <= 15; shelves++) {
                rand.setSeed(candidate);
                int[] levels = new int[3];
                for (slot = 0; slot < 3; slot++) {
                    levels[slot] = level(rand, slot, shelves, stack);
                }
                for (slot = 0; slot < 3; slot++) {
                    if (levels[slot] > 0) {
                        List<EnchantmentData> list = enchantments(rand, candidate, stack, slot, levels[slot]);
                        if (!list.isEmpty() && wanted.test(list)) {
                            throwCount = i;
                            result = list;
                            break search;
                        }
                    }
                }
            }
            if (i != -1) {
                for (int j = 0; j < 4; j++) {
                    seed = (seed * MULTIPLIER + ADDEND) & MASK;
                }
            }
        }
        if (result == null) {
            throw new CommandError("Could not find that combination");
        }
        StringBuilder names = new StringBuilder();
        for (EnchantmentData data : result) {
            names.append(names.length() == 0 ? "" : ", ")
                    .append(data.enchantment.getTranslatedName(data.enchantmentLevel));
        }
        final String summary = shelves + " bookshelves, slot " + (slot + 1) + ": " + names;
        if (simulate) {
            Chat.print("Would throw " + Math.max(0, throwCount) + " items" + (throwCount < 0 ? ", no dummy" : "")
                    + ". " + summary);
            return;
        }
        int available = countThrowable(player);
        if (throwCount > available) {
            throw new CommandError("You need " + throwCount + " junk items, you have " + available);
        }

        if (throwCount >= 0) {
            Chat.print("Throwing " + throwCount + " items, don't move");
            lookDown(player);
            final int total = throwCount;
            TaskManager.addLongTask(new LongTask() {
                private int thrown;

                @Override
                protected void taskTick() {
                    for (int i = 0; i < speed && thrown < total; i++) {
                        if (!throwOne(player)) {
                            reset("ran out of items, or a container is open");
                            return;
                        }
                        for (int j = 0; j < 4; j++) {
                            nextPlayerInt();
                        }
                        thrown++;
                    }
                    if (thrown >= total) {
                        setFinished();
                    }
                }

                @Override
                protected int getTimeout() {
                    return total + 100;
                }
            });
            TaskManager.addLongTask(new LongTask() {
                private int before;

                @Override
                public void start() {
                    before = enchantCount;
                    Chat.print("\u00a7lNow do a dummy enchantment (any item, any slot)");
                }

                @Override
                protected void taskTick() {
                    if (enchantCount > before) {
                        setFinished();
                    }
                }

                @Override
                protected int getTimeout() {
                    return Integer.MAX_VALUE;
                }
            });
        }
        TaskManager.addLongTask(new LongTask() {
            @Override
            protected void taskTick() {
                Chat.print("\u00a7a\u00a7lReady! " + summary);
                setFinished();
            }
        });
    }

    /** Only the main inventory and hotbar, never tools, armour or enchanted items. */
    private static boolean throwable(Slot slot) {
        ItemStack stack = slot.getStack();
        return slot.slotNumber >= 9 && slot.slotNumber < 45 && !stack.isEmpty() && !stack.isItemStackDamageable()
                && !stack.isItemEnchanted() && stack.getItem() != Items.ENCHANTED_BOOK;
    }

    private static int level(Random rand, int slot, int power, ItemStack stack) {
        int level = EnchantmentHelper.calcItemStackEnchantability(rand, slot, power, stack);
        return level < slot + 1 ? 0 : level;
    }

    private static List<EnchantmentData> enchantments(Random rand, int seed, ItemStack stack, int slot, int level) {
        rand.setSeed(seed + slot);
        List<EnchantmentData> list = EnchantmentHelper.buildEnchantmentList(rand, stack, level, false);
        if (stack.getItem() == Items.BOOK && list.size() > 1) {
            list.remove(rand.nextInt(list.size()));
        }
        return list;
    }

    private static int bookshelves(World world, BlockPos pos) {
        int count = 0;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if ((dz != 0 || dx != 0) && world.isAirBlock(pos.add(dx, 0, dz))
                        && world.isAirBlock(pos.add(dx, 1, dz))) {
                    count += shelf(world, pos.add(dx * 2, 0, dz * 2)) + shelf(world, pos.add(dx * 2, 1, dz * 2));
                    if (dx != 0 && dz != 0) {
                        count += shelf(world, pos.add(dx * 2, 0, dz)) + shelf(world, pos.add(dx * 2, 1, dz))
                                + shelf(world, pos.add(dx, 0, dz * 2)) + shelf(world, pos.add(dx, 1, dz * 2));
                    }
                }
            }
        }
        return count;
    }

    private static int shelf(World world, BlockPos pos) {
        return world.getBlockState(pos).getBlock() == Blocks.BOOKSHELF ? 1 : 0;
    }
}
