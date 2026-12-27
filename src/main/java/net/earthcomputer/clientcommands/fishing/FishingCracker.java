package net.earthcomputer.clientcommands.fishing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.task.LongTask;
import net.earthcomputer.clientcommands.task.TaskManager;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.network.play.client.CPacketPlayerTryUseItem;
import net.minecraft.network.play.server.SPacketEntityMetadata;
import net.minecraft.network.play.server.SPacketSoundEffect;
import net.minecraft.network.play.server.SPacketSpawnExperienceOrb;
import net.minecraft.network.play.server.SPacketSpawnObject;
import net.minecraft.network.play.server.SPacketTimeUpdate;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.storage.loot.LootContext;
import net.minecraft.world.storage.loot.LootTable;
import net.minecraft.world.storage.loot.LootTableList;
import net.minecraft.world.storage.loot.LootTableManager;

/**
 * 1.12.2 multiplayer fishing RNG cracker based on Earthcomputer's clientcommands FishingCracker.
 *
 * Features:
 * - O(1) lattice UUID seed cracking (FishRandom.getSeed)
 * - Exact 1.12.2 EntityFishHook physics + RNG simulation (including water splash & bite motionY)
 * - Instant auto-recast (0 durability lost) when the first bite window contains no desired goal
 * - Netty-thread SPacketTimeUpdate MSPT measurement & server tick delta tracking
 * - High-precision nanosecond spin-wait reel-in sending CPacketPlayerTryUseItem directly
 * - Item + XP orb pairing (Catch) with PseudoGravity's CombinedMedianEM timing auto-calibration
 * - Splash-sound pitch verification + fallback resync on mid-cast weather/bump desyncs
 * - MANUAL, AFK (auto-rethrow), and TEST modes, with multiple item & multi-enchantment goals
 */
public final class FishingCracker {
    public static final int RETHROW_COOLDOWN = 20;
    private static final int MAX_SIMULATION_TICKS = 10000;
    private static final int EXPECTED_WINDOW_SIZE = 21; // must be odd: [-10, +10]

    // Mode & goals
    public static volatile Mode mode = Mode.OFF;
    public static volatile boolean requireUnderBlock = true;
    public static final List<Goal> goals = new ArrayList<>();
    private static boolean hasWarnedMultipleEnchants = false;

    // Loot tracking
    private static LootTableManager cachedLootTables;
    private static LootTable cachedFishingTable;
    private static ItemStack actualLoot = ItemStack.EMPTY;
    private static final Catch[] expectedCatches = new Catch[EXPECTED_WINDOW_SIZE];
    private static final Map<Integer, Vec3d> recentItemSpawns = new LinkedHashMap<Integer, Vec3d>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Vec3d> eldest) {
            return size() > 32;
        }
    };

    // Bobber state
    private static ItemStack tool = ItemStack.EMPTY;
    private static EnumHand rodHand = EnumHand.MAIN_HAND;
    private static Vec3d bobberDestPos;
    private static long lastCrackedSeed = -1L;
    private static float expectedSplashPitch = Float.NaN;
    private static int biteStartTick = -1;
    private static int targetTickInBite = -1;
    private static int recastCount = 0;

    // Test mode state
    private static List<Catch> testPredictions;
    private static Vec3d testBobberPos;

    // Timing (updated on Netty IO thread for sub-millisecond accuracy)
    private static volatile long lastSplashTime;
    private static final long[] timeSyncTimes = new long[5];
    private static final long[] timeSyncWorldTicks = new long[5];
    private static volatile int serverMspt = 50;
    private static volatile int magicMillisecondsCorrection = 0;
    private static volatile boolean calibrationInitialized = false;
    private static volatile int scheduleToken = 0;

    private static final ScheduledExecutorService DELAY_EXECUTOR = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "cfish-timer");
        thread.setDaemon(true);
        return thread;
    });

    // State machine
    public static volatile State state = State.NOT_MANIPULATING;
    private static final Object STATE_LOCK = new Object();
    private static int stateTimeoutTicks = 0;

    // Fishing rod interaction guard
    private static int expectedFishingRodUses = 0;

    private FishingCracker() {
    }

    // region PUBLIC API & STATUS

    public enum Mode {
        OFF,
        MANUAL,
        AFK,
        TEST;

        public boolean isEnabled() {
            return this != OFF;
        }
    }

    public enum State {
        NOT_MANIPULATING,
        WAITING_FOR_BOBBER,
        WAITING_FOR_FIRST_BOBBER_TICK,
        WAITING_FOR_FISH,
        ASYNC_WAITING_FOR_FISH,
        WAITING_FOR_ITEM,
        WAITING_FOR_XP,
        WAITING_FOR_RETHROW
    }

    public static boolean canManipulateFishing() {
        if (mode == Mode.TEST) {
            return true;
        }
        return mode.isEnabled() && !goals.isEmpty();
    }

    public static void setMode(Mode newMode) {
        mode = newMode;
        if (newMode == Mode.OFF) {
            stopAndClearState();
        } else {
            synchronized (STATE_LOCK) {
                state = State.NOT_MANIPULATING;
                scheduleToken++;
                stateTimeoutTicks = 0;
            }
        }
    }

    public static int getMagicMillisecondsCorrection() {
        return getEffectiveOffset();
    }

    private static int getEffectiveOffset() {
        if (!calibrationInitialized) {
            return getLocalPing();
        }
        return magicMillisecondsCorrection;
    }

    public static void setMagicMillisecondsCorrection(int ms) {
        magicMillisecondsCorrection = ms;
        calibrationInitialized = true;
        CombinedMedianEM.reset();
    }

    public static void resetCalibration() {
        magicMillisecondsCorrection = 0;
        calibrationInitialized = false;
        CombinedMedianEM.reset();
    }

    public static int getServerMspt() {
        return serverMspt;
    }

    public static int getLocalPing() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.isSingleplayer() || mc.player == null || mc.player.connection == null) {
            return 0;
        }
        NetworkPlayerInfo info = mc.player.connection.getPlayerInfo(mc.player.getUniqueID());
        if (info == null) {
            return 0;
        }
        return Math.max(0, info.getResponseTime());
    }

    public static String getStatusSummary() {
        return String.format(
                "cfish: mode=%s, state=%s, goals=%d, requireBlock=%s, mspt=%dms, ping=%dms, offset=%dms%s, samples=%d",
                mode.name().toLowerCase(), state.name(), goals.size(), requireUnderBlock ? "on" : "off",
                serverMspt, getLocalPing(),
                getEffectiveOffset(), calibrationInitialized ? "" : " (auto)",
                CombinedMedianEM.data.size());
    }

    public static void onDisconnect() {
        stopAndClearState();
        Arrays.fill(timeSyncTimes, 0L);
        Arrays.fill(timeSyncWorldTicks, 0L);
        serverMspt = 50;
        calibrationInitialized = false;
        CombinedMedianEM.reset();
        recentItemSpawns.clear();
        hasWarnedMultipleEnchants = false;
    }

    private static void stopAndClearState() {
        synchronized (STATE_LOCK) {
            state = State.NOT_MANIPULATING;
            scheduleToken++;
            stateTimeoutTicks = 0;
        }
        expectedFishingRodUses = 0;
        recastCount = 0;
        testPredictions = null;
        bobberDestPos = null;
        lastCrackedSeed = -1L;
        expectedSplashPitch = Float.NaN;
    }

    // endregion

    // region ROD INTERACTION & STATE MANAGEMENT

    private static EnumHand findRodHand(EntityPlayerSP player) {
        if (player.getHeldItem(rodHand).getItem() instanceof ItemFishingRod) {
            return rodHand;
        }
        if (player.getHeldItemMainhand().getItem() instanceof ItemFishingRod) {
            return EnumHand.MAIN_HAND;
        }
        if (player.getHeldItemOffhand().getItem() instanceof ItemFishingRod) {
            return EnumHand.OFF_HAND;
        }
        return null;
    }

    private static boolean internalInteractFishingBobber() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.player;
        if (player != null && mc.playerController != null && mc.world != null) {
            EnumHand hand = findRodHand(player);
            if (hand != null) {
                rodHand = hand;
                expectedFishingRodUses++;
                mc.playerController.processRightClick(player, mc.world, hand);
                return true;
            }
        }
        return false;
    }

    public static boolean retractFishingBobber() {
        return internalInteractFishingBobber();
    }

    public static boolean throwFishingBobber() {
        if (internalInteractFishingBobber()) {
            EntityPlayerSP player = Minecraft.getMinecraft().player;
            if (player != null) {
                handleFishingRodThrow(player.getHeldItem(rodHand), rodHand);
                return true;
            }
        }
        return false;
    }

    private static void handleFishingRodThrow(ItemStack stack, EnumHand hand) {
        synchronized (STATE_LOCK) {
            stateTimeoutTicks = 0;
            scheduleToken++;
            state = State.WAITING_FOR_BOBBER;
        }
        tool = stack.copy();
        rodHand = hand;
        expectedSplashPitch = Float.NaN;
        biteStartTick = -1;
        targetTickInBite = -1;
    }

    /**
     * Stops manipulation without triggering AFK rethrow (used for setup/configuration errors).
     */
    private static void stopOnError() {
        synchronized (STATE_LOCK) {
            scheduleToken++;
            stateTimeoutTicks = 0;
            state = State.NOT_MANIPULATING;
        }
    }

    public static void reset() {
        synchronized (STATE_LOCK) {
            scheduleToken++;
            stateTimeoutTicks = 0;
            state = State.NOT_MANIPULATING;

            if (canManipulateFishing() && mode == Mode.AFK) {
                state = State.WAITING_FOR_RETHROW;
                TaskManager.addLongTask(new LongTask() {
                    private int counter = RETHROW_COOLDOWN;

                    @Override
                    protected void taskTick() {
                        synchronized (STATE_LOCK) {
                            if (state != State.WAITING_FOR_RETHROW || mode != Mode.AFK || goals.isEmpty()) {
                                setFinished();
                                return;
                            }
                        }
                        if (--counter <= 0) {
                            synchronized (STATE_LOCK) {
                                if (state == State.WAITING_FOR_RETHROW && mode == Mode.AFK && !goals.isEmpty()) {
                                    EntityPlayerSP p = Minecraft.getMinecraft().player;
                                    if (p != null && p.fishEntity != null) {
                                        retractFishingBobber();
                                    }
                                    if (!throwFishingBobber()) {
                                        state = State.NOT_MANIPULATING;
                                        Chat.error("cfish: AFK rethrow stopped (no fishing rod in hand)");
                                    }
                                }
                            }
                            setFinished();
                        }
                    }

                    @Override
                    protected int getTimeout() {
                        return RETHROW_COOLDOWN + 40;
                    }
                });
            }
        }
    }

    public static void onThrownFishingRod(ItemStack stack, EnumHand hand) {
        if (expectedFishingRodUses > 0) {
            expectedFishingRodUses--;
            return;
        }
        recastCount = 0;
        handleFishingRodThrow(stack, hand);
    }

    public static void onRetractedFishingRod() {
        if (expectedFishingRodUses > 0) {
            expectedFishingRodUses--;
            return;
        }
        if (mode == Mode.TEST) {
            return;
        }
        synchronized (STATE_LOCK) {
            scheduleToken++;
            state = State.NOT_MANIPULATING;
            stateTimeoutTicks = 0;
        }
    }

    public static void tick(Minecraft mc) {
        if (!mode.isEnabled() || mc.player == null || mc.world == null) {
            return;
        }
        // Recover cleanly from missed catches / vanished bobbers so AFK mode never gets stuck.
        // Note: do NOT check mc.player.fishEntity == null during WAITING_FOR_FISH because in 1.12.2
        // SPacketDestroyEntities for a retracted bobber arrives after SPacketSpawnObject for the new
        // bobber, causing vanilla EntityFishHook.setDead() to null out player.fishEntity even while
        // the new bobber is alive on the server!
        State current = state;
        if (current == State.WAITING_FOR_BOBBER
                || current == State.WAITING_FOR_FIRST_BOBBER_TICK
                || current == State.WAITING_FOR_ITEM
                || current == State.WAITING_FOR_XP) {
            if (++stateTimeoutTicks > 60) {
                if (current == State.WAITING_FOR_ITEM || current == State.WAITING_FOR_XP) {
                    Chat.error("cfish: missed catch (no item/xp received), resetting");
                }
                reset();
            }
        } else {
            stateTimeoutTicks = 0;
        }
    }

    // endregion

    // region NETWORK & PACKET HANDLERS

    /**
     * Called on the Netty IO thread at HEAD of NetHandlerPlayClient.handleSpawnObject.
     */
    public static void onFishingBobberEntityNetwork(SPacketSpawnObject packet) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (player == null || !canManipulateFishing()) {
            return;
        }
        if (packet.getType() != 90 || packet.getData() != player.getEntityId()) {
            return;
        }

        synchronized (STATE_LOCK) {
            if (state != State.WAITING_FOR_BOBBER) {
                return;
            }
            state = State.WAITING_FOR_FIRST_BOBBER_TICK;
            stateTimeoutTicks = 0;
        }
    }

    /**
     * Called on the main client thread at TAIL of NetHandlerPlayClient.handleSpawnObject.
     *
     * @param originalData the packet's data field captured at HEAD before vanilla zeroes it for EntityFishHook
     */
    public static void onSpawnObjectMain(SPacketSpawnObject packet, int originalData) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.player;
        if (player == null || !canManipulateFishing()) {
            return;
        }
        if (packet.getType() == 2) {
            recentItemSpawns.put(packet.getEntityID(), new Vec3d(packet.getX(), packet.getY(), packet.getZ()));
            return;
        }
        if (packet.getType() == 90 && originalData == player.getEntityId()) {
            Vec3d pos = new Vec3d(packet.getX(), packet.getY(), packet.getZ());
            Vec3d vel = new Vec3d(
                    packet.getSpeedX() / 8000.0D,
                    packet.getSpeedY() / 8000.0D,
                    packet.getSpeedZ() / 8000.0D);
            processBobberSpawn(packet.getUniqueId(), pos, vel);
        }
    }

    /**
     * Called on the main client thread at TAIL of NetHandlerPlayClient.handleEntityMetadata.
     */
    public static void onEntityMetadataMain(SPacketEntityMetadata packet) {
        if (!canManipulateFishing()) {
            return;
        }
        if (state != State.WAITING_FOR_ITEM && mode != Mode.TEST) {
            return;
        }
        List<EntityDataManager.DataEntry<?>> entries = packet.getDataManagerEntries();
        if (entries == null) {
            return;
        }
        ItemStack stack = null;
        for (EntityDataManager.DataEntry<?> entry : entries) {
            Object val = entry.getValue();
            if (val instanceof ItemStack) {
                ItemStack candidate = (ItemStack) val;
                if (!candidate.isEmpty()) {
                    stack = candidate;
                    break;
                }
            }
        }
        if (stack == null) {
            return;
        }
        Vec3d pos = recentItemSpawns.get(packet.getEntityId());
        if (pos == null) {
            World world = Minecraft.getMinecraft().world;
            if (world != null) {
                Entity e = world.getEntityByID(packet.getEntityId());
                if (e instanceof EntityItem) {
                    pos = new Vec3d(e.posX, e.posY, e.posZ);
                }
            }
        }
        if (pos != null) {
            processItemSpawn(pos, stack.copy());
        }
    }

    /**
     * Called on the main client thread at TAIL of NetHandlerPlayClient.handleSpawnExperienceOrb.
     */
    public static void onExperienceOrbSpawnMain(SPacketSpawnExperienceOrb packet) {
        if (canManipulateFishing()) {
            processExperienceOrbSpawn(packet.getX(), packet.getY(), packet.getZ(), packet.getXPValue());
        }
    }

    /**
     * Called on the Netty IO thread at HEAD of NetHandlerPlayClient.handleTimeUpdate.
     * Continuously measures live server MSPT from server world-tick deltas.
     */
    public static void onTimeSyncNetwork(SPacketTimeUpdate packet) {
        long time = System.nanoTime();
        long worldTicks = packet.getTotalWorldTime();

        long prevWorldTicks = timeSyncWorldTicks[timeSyncWorldTicks.length - 1];
        long deltaTicksLong = prevWorldTicks == 0L ? 20L : (worldTicks - prevWorldTicks);
        if (prevWorldTicks != 0L && deltaTicksLong <= 0L) {
            // Ignore duplicate or plugin-injected time packets with no server tick advancement
            return;
        }

        System.arraycopy(timeSyncTimes, 1, timeSyncTimes, 0, timeSyncTimes.length - 1);
        System.arraycopy(timeSyncWorldTicks, 1, timeSyncWorldTicks, 0, timeSyncWorldTicks.length - 1);
        timeSyncTimes[timeSyncTimes.length - 1] = time;
        timeSyncWorldTicks[timeSyncWorldTicks.length - 1] = worldTicks;

        if (timeSyncTimes[0] != 0L && timeSyncWorldTicks[0] != 0L) {
            long totalSpanTicks = worldTicks - timeSyncWorldTicks[0];
            if (totalSpanTicks > 0L) {
                int measured = (int) ((time - timeSyncTimes[0]) / (totalSpanTicks * 1_000_000L));
                serverMspt = Math.max(10, Math.min(500, measured));
            }
        }
    }

    /**
     * Called on the Netty IO thread at HEAD of NetHandlerPlayClient.handleSoundEffect.
     * Anchors the reel-in timer directly to the server's exact bite-start packet (ENTITY_BOBBER_SPLASH),
     * eliminating multi-second wait drift, Math.ceil tick-rounding noise, and tab-list ping jumps.
     */
    public static void onSoundEffectNetwork(SPacketSoundEffect packet) {
        if (!canManipulateFishing() || packet.getSound() != SoundEvents.ENTITY_BOBBER_SPLASH) {
            return;
        }
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (player == null) {
            return;
        }
        Vec3d refPos = bobberDestPos;
        if (refPos == null && player.fishEntity != null) {
            refPos = new Vec3d(player.fishEntity.posX, player.fishEntity.posY, player.fishEntity.posZ);
        }
        if (refPos == null
                || Math.abs(packet.getX() - refPos.x) >= 1.5D
                || Math.abs(packet.getZ() - refPos.z) >= 1.5D) {
            return;
        }
        long now = System.nanoTime();
        final float actualPitch = packet.getPitch();

        if (mode == Mode.TEST) {
            if (now - lastSplashTime < 400_000_000L) {
                return;
            }
            lastSplashTime = now;
            if (!Float.isNaN(expectedSplashPitch)) {
                boolean synced = Math.abs(actualPitch - expectedSplashPitch) < 1e-5F;
                Minecraft.getMinecraft().addScheduledTask(() -> Chat.print(
                        synced ? "\u00a7acfish [test]: bite started, simulation 100% in sync!"
                               : "\u00a7ecfish [test]: bite pitch mismatch (expected " + expectedSplashPitch + ", got " + actualPitch + ")"));
            }
            return;
        }

        synchronized (STATE_LOCK) {
            if (state != State.WAITING_FOR_FISH) {
                return;
            }
            if (!Float.isNaN(expectedSplashPitch) && Math.abs(actualPitch - expectedSplashPitch) < 1e-5F) {
                lastSplashTime = now;
                int mspt = serverMspt;
                int offsetMs = getEffectiveOffset();
                int delay = targetTickInBite * mspt + mspt / 2 - offsetMs;
                scheduleReelInLocked(delay, now);
                return;
            }
        }

        // Ignore duplicate packets or nearby players' splashes when pitch doesn't match
        if (now - lastSplashTime < 400_000_000L) {
            return;
        }
        lastSplashTime = now;

        // Rare mid-cast desync (e.g. rain toggled or bobber bumped): attempt pitch-search recovery on main thread
        if (lastCrackedSeed >= 0L && Math.abs(packet.getX() - refPos.x) < 1.0D && Math.abs(packet.getZ() - refPos.z) < 1.0D) {
            Minecraft.getMinecraft().addScheduledTask(() -> trySplashPitchRecovery(actualPitch, now));
        }
    }

    private static void scheduleReelInLocked(int delayMs, long referenceNanoTime) {
        state = State.ASYNC_WAITING_FOR_FISH;
        final int token = ++scheduleToken;
        final long targetTime = referenceNanoTime + delayMs * 1_000_000L;
        final EnumHand handToUse = rodHand;

        DELAY_EXECUTOR.schedule(() -> {
            if (!mode.isEnabled() || mode == Mode.TEST) {
                return;
            }
            while (System.nanoTime() - targetTime < 0L) {
                if (state != State.ASYNC_WAITING_FOR_FISH || scheduleToken != token) {
                    return;
                }
            }
            synchronized (STATE_LOCK) {
                if (state != State.ASYNC_WAITING_FOR_FISH || scheduleToken != token) {
                    return;
                }
                state = State.WAITING_FOR_ITEM;
                stateTimeoutTicks = 0;
            }
            Minecraft mc = Minecraft.getMinecraft();
            EntityPlayerSP player = mc.player;
            if (player != null && player.connection != null) {
                NetHandlerPlayClient connection = player.connection;
                connection.sendPacket(new CPacketPlayerTryUseItem(handToUse));
                mc.addScheduledTask(() -> {
                    EntityPlayerSP p = mc.player;
                    if (p != null) {
                        p.swingArm(handToUse);
                    }
                });
            }
        }, Math.max(0L, delayMs - 100L), TimeUnit.MILLISECONDS);
    }

    // endregion

    // region BOBBER SIMULATION & GOAL SEARCH

    private static void processBobberSpawn(UUID fishingBobberUUID, Vec3d pos, Vec3d velocity) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.player;
        if (player == null || mc.world == null) {
            return;
        }

        if (mode == Mode.TEST) {
            runTestPrediction(mc, fishingBobberUUID, pos, velocity);
            return;
        }

        synchronized (STATE_LOCK) {
            if (state != State.WAITING_FOR_FIRST_BOBBER_TICK) {
                return;
            }
            state = State.WAITING_FOR_FISH;
            stateTimeoutTicks = 0;
        }

        long seed = FishRandom.getSeed(fishingBobberUUID);
        if (seed < 0L) {
            Chat.error("cfish: failed to crack bobber UUID seed (server may use secure UUIDs)");
            stopOnError();
            return;
        }
        lastCrackedSeed = seed;

        if (tool.isEmpty() || !(tool.getItem() instanceof ItemFishingRod)) {
            EnumHand h = findRodHand(player);
            if (h != null) {
                rodHand = h;
                tool = player.getHeldItem(h).copy();
            }
        }

        SimulatedFishingBobber bobber = new SimulatedFishingBobber(mc.world, player, seed, tool, pos, velocity);

        boolean wasCatchingFish = false;
        int firstCatchableTick = -1;
        List<Catch> possibleExpectedCatches = new ArrayList<>();
        List<Vec3d> catchPositions = new ArrayList<>();

        for (int ticks = 0; ticks < MAX_SIMULATION_TICKS; ticks++) {
            bobber.tick();
            if (bobber.failedReason != null) {
                Chat.error("cfish: simulation aborted (" + bobber.failedReason + ")");
                stopOnError();
                return;
            }

            if (bobber.canCatchFish()) {
                if (!wasCatchingFish) {
                    if (requireUnderBlock && !bobber.isUnderBlock()) {
                        Chat.error("cfish: bobber is not under a block! Trap it under a lily pad, glass, or trapdoor above the water (or run /cfish requireblock off)");
                        stopOnError();
                        return;
                    }
                    firstCatchableTick = ticks;
                }
                List<Catch> catches = bobber.generateLoot();
                possibleExpectedCatches.add(catches.isEmpty() ? new Catch(ItemStack.EMPTY, 0) : catches.get(0));
                catchPositions.add(new Vec3d(bobber.posX, bobber.posY, bobber.posZ));
                wasCatchingFish = true;
            } else if (wasCatchingFish) {
                break;
            }
        }

        // Choose the best matching tick inside the bite window (preferring ticks whose neighbors also match)
        int ourExpectedCatchIndex = pickBestMatchingIndex(possibleExpectedCatches, firstCatchableTick);

        if (ourExpectedCatchIndex == -1) {
            // Check for impossible goals / multi-enchant book warnings
            if (checkImpossibleGoals()) {
                stopOnError();
                return;
            }
            recastCount++;
            if (retractFishingBobber()) {
                if (!throwFishingBobber()) {
                    reset();
                }
            } else {
                reset();
            }
            return;
        }

        int ticksUntilOurItem = firstCatchableTick + ourExpectedCatchIndex;
        bobberDestPos = catchPositions.get(ourExpectedCatchIndex);
        expectedSplashPitch = bobber.lastSplashPitch;
        biteStartTick = firstCatchableTick;
        targetTickInBite = ourExpectedCatchIndex;

        Arrays.fill(expectedCatches, null);
        int center = expectedCatches.length / 2;
        int start = Math.max(0, ourExpectedCatchIndex - center);
        int end = Math.min(possibleExpectedCatches.size(), ourExpectedCatchIndex + 1 + center);
        for (int i = start; i < end; i++) {
            expectedCatches[i - ourExpectedCatchIndex + center] = possibleExpectedCatches.get(i);
        }

        Catch targetCatch = possibleExpectedCatches.get(ourExpectedCatchIndex);
        double etaSec = (ticksUntilOurItem * serverMspt) / 1000.0D;
        Chat.print(String.format(
                "\u00a7acfish: found %s (in ~%.1fs, tick %d, bite+%d%s)",
                describe(targetCatch.loot), etaSec, ticksUntilOurItem, ourExpectedCatchIndex,
                recastCount > 0 ? ", " + recastCount + " recasts" : ""));
        recastCount = 0;
    }

    private static int pickBestMatchingIndex(List<Catch> catches, int firstCatchableTick) {
        if (catches.isEmpty()) {
            return -1;
        }
        // Only pick ticks far enough into the bite window that the splash-anchored reel-in packet
        // can reliably arrive on time (delay = tick * mspt + mspt/2 - offset >= 20ms).
        int mspt = serverMspt;
        int offsetMs = getEffectiveOffset();
        int minReachableTick = Math.max(1, (int) Math.ceil((offsetMs + 25.0D - mspt / 2.0D) / mspt));

        int bestIndex = -1;
        int bestScore = 0;
        for (int i = minReachableTick; i < catches.size(); i++) {
            if (!matchesAnyGoal(catches.get(i).loot)) {
                continue;
            }
            int score = 1;
            if (i > 0 && matchesAnyGoal(catches.get(i - 1).loot)) {
                score++;
            }
            if (i + 1 < catches.size() && matchesAnyGoal(catches.get(i + 1).loot)) {
                score++;
            }
            // Prefer interior ticks slightly for safer window margins
            int marginBonus = (i > minReachableTick && i + 1 < catches.size()) ? 1 : 0;
            int totalScore = score * 2 + marginBonus;
            if (totalScore > bestScore) {
                bestScore = totalScore;
                bestIndex = i;
            }
        }
        return bestIndex;
    }

    private static boolean matchesAnyGoal(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        for (Goal goal : goals) {
            if (goal.test(stack)) {
                return true;
            }
        }
        return false;
    }

    private static boolean checkImpossibleGoals() {
        boolean allImpossible = true;
        for (Goal goal : goals) {
            if (goal.item == Items.ENCHANTED_BOOK && goal.enchantments.size() >= 2 && !hasWarnedMultipleEnchants) {
                Chat.print("\u00a7bcfish: tip - enchanted books with 2+ specific enchantments from fishing are very rare (1.12.2 can still roll them, so this may take many recasts)");
                hasWarnedMultipleEnchants = true;
            }
            if (goal.isPossibleFishingLoot()) {
                allImpossible = false;
            }
        }
        if (allImpossible) {
            Chat.error("cfish: none of your goals can be obtained from vanilla 1.12.2 fishing loot!");
            return true;
        }
        return false;
    }

    private static void runTestPrediction(Minecraft mc, UUID uuid, Vec3d pos, Vec3d velocity) {
        long seed = FishRandom.getSeed(uuid);
        if (seed < 0L) {
            Chat.error("cfish [test]: failed to crack bobber UUID seed");
            return;
        }
        EnumHand hand = findRodHand(mc.player);
        ItemStack rod = hand != null ? mc.player.getHeldItem(hand) : ItemStack.EMPTY;
        SimulatedFishingBobber bobber = new SimulatedFishingBobber(mc.world, mc.player, seed, rod, pos, velocity);

        boolean wasCatching = false;
        int startTick = -1;
        List<Catch> predictions = new ArrayList<>();
        Vec3d dest = pos;

        for (int t = 0; t < MAX_SIMULATION_TICKS; t++) {
            bobber.tick();
            if (bobber.failedReason != null) {
                Chat.error("cfish [test]: bobber simulation stopped (" + bobber.failedReason + ")");
                return;
            }
            if (bobber.canCatchFish()) {
                if (!wasCatching) {
                    startTick = t;
                }
                List<Catch> loot = bobber.generateLoot();
                predictions.add(loot.isEmpty() ? new Catch(ItemStack.EMPTY, 0) : loot.get(0));
                dest = new Vec3d(bobber.posX, bobber.posY, bobber.posZ);
                wasCatching = true;
            } else if (wasCatching) {
                break;
            }
        }

        boolean underBlock = bobber.isUnderBlock();
        expectedSplashPitch = bobber.lastSplashPitch;
        testPredictions = predictions;
        testBobberPos = dest;
        Chat.print(String.format("cfish [test]: bite in %d ticks (~%.1fs), window %d ticks, underBlock=%s. Highlights:",
                startTick, (startTick * serverMspt) / 1000.0D, predictions.size(),
                underBlock ? "\u00a7ayes\u00a7r" : "\u00a7cno\u00a7r"));
        if (!underBlock) {
            Chat.print("\u00a7ecfish [test]: tip - trap your bobber under a lily pad, glass, or trapdoor so it cannot bob out of water");
        }
        int shown = 0;
        for (int i = 0; i < predictions.size(); i++) {
            Catch c = predictions.get(i);
            if (c.loot.getItem() == Items.ENCHANTED_BOOK || c.loot.isItemEnchanted()
                    || c.loot.getItem() == Items.NAME_TAG || c.loot.getItem() == Items.SADDLE) {
                Chat.print("  +" + i + "t: " + describe(c.loot) + " (+" + c.experience + "xp)");
                shown++;
            }
        }
        if (shown == 0) {
            Chat.print("  (no treasure items in first bite; reel in during bite to verify prediction)");
        }
    }

    /**
     * Fallback recovery if a mid-cast event (e.g. weather change or mob bump) desynced the bobber simulation.
     * Scans forward from the cracked UUID seed for the exact two nextFloat() calls that produced the splash pitch.
     */
    private static void trySplashPitchRecovery(float actualPitch, long splashNanoTime) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.player;
        if (player == null || mc.world == null || lastCrackedSeed < 0L) {
            return;
        }
        synchronized (STATE_LOCK) {
            if (state != State.WAITING_FOR_FISH && state != State.ASYNC_WAITING_FOR_FISH) {
                return;
            }
        }

        // Advance past the UUID (4 LCG calls) to search from after entity creation
        long stateRng = lastCrackedSeed;
        for (int i = 0; i < 4; i++) {
            stateRng = FishRandom.advance(stateRng);
        }

        long matchedAfterPitch = -1L;
        for (int i = 0; i < 100000; i++) {
            long one = FishRandom.advance(stateRng);
            long two = FishRandom.advance(one);
            float a = (int) (one >>> 24) / (float) (1 << 24);
            float b = (int) (two >>> 24) / (float) (1 << 24);
            if (Math.abs(1.0F + (a - b) * 0.4F - actualPitch) < 1e-6F) {
                matchedAfterPitch = two;
                break;
            }
            stateRng = one;
        }

        if (matchedAfterPitch < 0L) {
            Chat.error("cfish: simulation desynced and splash pitch recovery failed");
            return;
        }

        TrackedRandom rand = new TrackedRandom(matchedAfterPitch);
        int window = MathHelper.getInt(rand, 20, 40);
        float luck = EnchantmentHelper.getFishingLuckBonus(tool) + player.getLuck();
        List<Catch> recovered = new ArrayList<>();
        for (int tick = 0; tick < window; tick++) {
            recovered.add(generateSingleCatch(rand.copyForLoot(), luck));
            // Each tick during ticksCatchable > 0 in 1.12.2 consumes 5 floats:
            // 1 (bobbing motionY) + 1 (rain check) + 1 (sky check) + 2 (bite downward motionY)
            for (int j = 0; j < 5; j++) {
                rand.nextFloat();
            }
        }

        int mspt = serverMspt;
        int offsetMs = getEffectiveOffset();
        int minTick = Math.max(1, (int) Math.ceil((offsetMs + 25.0D - mspt / 2.0D) / mspt));
        int bestIdx = -1;
        for (int i = minTick; i < recovered.size(); i++) {
            if (matchesAnyGoal(recovered.get(i).loot)) {
                bestIdx = i;
                break;
            }
        }
        if (bestIdx < 0) {
            Chat.print("\u00a7ecfish: simulation desynced; recovered bite has no matching goal");
            return;
        }

        if (player.fishEntity != null) {
            bobberDestPos = new Vec3d(player.fishEntity.posX, player.fishEntity.posY, player.fishEntity.posZ);
        }
        Arrays.fill(expectedCatches, null);
        int center = expectedCatches.length / 2;
        for (int i = Math.max(0, bestIdx - center), e = Math.min(recovered.size(), bestIdx + 1 + center); i < e; i++) {
            expectedCatches[i - bestIdx + center] = recovered.get(i);
        }

        int delay = bestIdx * mspt + mspt / 2 - offsetMs;
        Chat.print("\u00a7ecfish: recovered from desync! Reeling at bite+" + bestIdx + "t for " + describe(recovered.get(bestIdx).loot));
        synchronized (STATE_LOCK) {
            if (state == State.WAITING_FOR_FISH) {
                scheduleReelInLocked(delay, splashNanoTime);
            }
        }
    }

    // endregion

    // region CATCH VERIFICATION & TIMING CALIBRATION

    private static void processItemSpawn(Vec3d pos, ItemStack stack) {
        if (mode == Mode.TEST) {
            if (testPredictions != null && testBobberPos != null
                    && Math.abs(pos.x - testBobberPos.x) < 1.5D
                    && Math.abs(pos.z - testBobberPos.z) < 1.5D
                    && Math.abs(pos.y - testBobberPos.y) < 5.0D) {
                actualLoot = stack;
            }
            return;
        }

        synchronized (STATE_LOCK) {
            if (state != State.WAITING_FOR_ITEM || bobberDestPos == null) {
                return;
            }
            if (Math.abs(pos.x - bobberDestPos.x) >= 1.5D
                    || Math.abs(pos.z - bobberDestPos.z) >= 1.5D
                    || Math.abs(pos.y - bobberDestPos.y) >= 5.0D) {
                return;
            }
            state = State.WAITING_FOR_XP;
            stateTimeoutTicks = 0;
        }

        actualLoot = stack;
    }

    private static void processExperienceOrbSpawn(double x, double y, double z, int experienceAmount) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (player == null) {
            return;
        }
        if (Math.abs(x - player.posX) >= 1.5D || Math.abs(z - player.posZ) >= 1.5D || Math.abs(y - player.posY) >= 2.0D) {
            return;
        }

        if (mode == Mode.TEST) {
            if (testPredictions != null && !actualLoot.isEmpty()) {
                Catch got = new Catch(actualLoot, experienceAmount);
                List<Integer> matched = new ArrayList<>();
                for (int i = 0; i < testPredictions.size(); i++) {
                    if (got.equals(testPredictions.get(i))) {
                        matched.add(i);
                    }
                }
                Chat.print("cfish [test]: caught " + describe(actualLoot) + " (+" + experienceAmount + "xp)"
                        + (matched.isEmpty() ? " \u00a7c(NOT in prediction!)" : " \u00a7amatches bite ticks " + matched));
                actualLoot = ItemStack.EMPTY;
                testPredictions = null;
            }
            return;
        }

        synchronized (STATE_LOCK) {
            if (state != State.WAITING_FOR_XP) {
                return;
            }
            reset();
        }

        Catch actualCatch = new Catch(actualLoot, experienceAmount);
        actualLoot = ItemStack.EMPTY;
        int center = expectedCatches.length / 2;
        Catch expectedCatch = expectedCatches[center];

        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < expectedCatches.length; i++) {
            if (actualCatch.equals(expectedCatches[i])) {
                indices.add(i - center);
            }
        }

        int usedOffset = getEffectiveOffset();
        if (actualCatch.equals(expectedCatch)) {
            Chat.print("\u00a7acfish: HIT! " + describe(actualCatch.loot) + " (offset " + usedOffset + "ms)");
        } else {
            Chat.error("cfish: missed (" + describe(actualCatch.loot) + " +" + experienceAmount + "xp), offsets=" + indices
                    + ", offset=" + usedOffset + "ms");
        }

        if (!indices.isEmpty()) {
            if (CombinedMedianEM.data.size() >= 10) {
                CombinedMedianEM.data.remove(0);
            }
            ArrayList<Double> sample = new ArrayList<>();
            int mspt = serverMspt;
            for (int index : indices) {
                sample.add((double) (index * mspt) + usedOffset);
            }
            CombinedMedianEM.data.add(sample);

            double minVal = Double.POSITIVE_INFINITY;
            double maxVal = Double.NEGATIVE_INFINITY;
            for (ArrayList<Double> s : CombinedMedianEM.data) {
                for (Double v : s) {
                    if (v < minVal) {
                        minVal = v;
                    }
                    if (v > maxVal) {
                        maxVal = v;
                    }
                }
            }
            CombinedMedianEM.begintime = (int) Math.floor(minVal) - mspt;
            CombinedMedianEM.endtime = (int) Math.ceil(maxVal) + mspt;
            CombinedMedianEM.width = mspt;
            CombinedMedianEM.run();
            if (Double.isFinite(CombinedMedianEM.mu)) {
                magicMillisecondsCorrection = (int) Math.round(CombinedMedianEM.mu);
                calibrationInitialized = true;
            }
        }
    }

    // endregion

    // region LOOT HELPERS

    private static LootTable getFishingLootTable() {
        if (cachedLootTables == null) {
            cachedLootTables = new LootTableManager(null);
            cachedFishingTable = cachedLootTables.getLootTableFromLocation(LootTableList.GAMEPLAY_FISHING);
        }
        return cachedFishingTable;
    }

    private static Catch generateSingleCatch(Random rand, float luck) {
        LootTable table = getFishingLootTable();
        LootContext context = new LootContext(luck, null, cachedLootTables, null, null, null);
        List<ItemStack> loot = table.generateLootForPools(rand, context);
        ItemStack stack = loot.isEmpty() ? ItemStack.EMPTY : loot.get(0);
        int xp = rand.nextInt(6) + 1;
        return new Catch(stack, xp);
    }

    public static String describe(ItemStack stack) {
        if (stack.isEmpty()) {
            return "nothing";
        }
        StringBuilder text = new StringBuilder(stack.getDisplayName());
        if (stack.getCount() > 1) {
            text.append(" x").append(stack.getCount());
        }
        if (stack.isItemDamaged()) {
            text.append(" (dmg ").append(stack.getItemDamage()).append(')');
        }
        EnchantmentHelper.getEnchantments(stack).forEach(
                (enchantment, level) -> text.append(", ").append(enchantment.getTranslatedName(level)));
        return text.toString();
    }

    // endregion

    // region DATA CLASSES: Goal, Catch, TrackedRandom

    public static final class Goal {
        private static Set<Item> vanillaFishingItems;

        private static Set<Item> getVanillaFishingItems() {
            if (vanillaFishingItems == null) {
                vanillaFishingItems = new java.util.HashSet<>(Arrays.asList(
                        Items.FISH, Items.LEATHER_BOOTS, Items.LEATHER, Items.BONE, Items.POTIONITEM,
                        Items.STRING, Items.FISHING_ROD, Items.BOWL, Items.STICK, Items.DYE,
                        Item.getItemFromBlock(Blocks.TRIPWIRE_HOOK), Items.ROTTEN_FLESH,
                        Item.getItemFromBlock(Blocks.WATERLILY),
                        Items.NAME_TAG, Items.SADDLE, Items.BOW, Items.ENCHANTED_BOOK
                ));
            }
            return vanillaFishingItems;
        }

        public final Item item;
        public final int metadata; // -1 means any metadata
        public final Map<Enchantment, Integer> enchantments;
        public final Set<Enchantment> excludedEnchantments;
        public final boolean excludeCurses;
        public final String description;

        public Goal(Item item, int metadata, Map<Enchantment, Integer> enchantments,
                Set<Enchantment> excludedEnchantments, boolean excludeCurses, String description) {
            this.item = item;
            this.metadata = metadata;
            this.enchantments = Collections.unmodifiableMap(new LinkedHashMap<>(enchantments));
            this.excludedEnchantments = Collections.unmodifiableSet(new java.util.LinkedHashSet<>(excludedEnchantments));
            this.excludeCurses = excludeCurses;
            this.description = description;
        }

        public boolean test(ItemStack stack) {
            if (stack.isEmpty() || stack.getItem() != item) {
                return false;
            }
            if (metadata >= 0 && !stack.isItemStackDamageable() && stack.getMetadata() != metadata) {
                return false;
            }
            if (!enchantments.isEmpty() || !excludedEnchantments.isEmpty() || excludeCurses) {
                Map<Enchantment, Integer> found = EnchantmentHelper.getEnchantments(stack);
                for (Map.Entry<Enchantment, Integer> req : enchantments.entrySet()) {
                    Integer lvl = found.get(req.getKey());
                    if (lvl == null || lvl < req.getValue()) {
                        return false;
                    }
                }
                if (excludeCurses) {
                    for (Enchantment ench : found.keySet()) {
                        if (ench.isCurse()) {
                            return false;
                        }
                    }
                }
                for (Enchantment forbidden : excludedEnchantments) {
                    if (found.containsKey(forbidden)) {
                        return false;
                    }
                }
            }
            return true;
        }

        public boolean isPossibleFishingLoot() {
            if (!getVanillaFishingItems().contains(item)) {
                return false;
            }
            if (!enchantments.isEmpty() && item != Items.ENCHANTED_BOOK && item != Items.BOW && item != Items.FISHING_ROD) {
                return false;
            }
            for (Enchantment req : enchantments.keySet()) {
                if (excludedEnchantments.contains(req) || (excludeCurses && req.isCurse())) {
                    return false;
                }
            }
            return true;
        }
    }

    public static final class Catch {
        public final ItemStack loot;
        public final int experience;

        public Catch(ItemStack loot, int experience) {
            this.loot = loot == null ? ItemStack.EMPTY : loot.copy();
            this.experience = experience;
        }

        @Override
        public int hashCode() {
            return 31 * Objects.hash(loot.getItem(), loot.getMetadata(), loot.getCount(), loot.getTagCompound()) + experience;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Catch)) {
                return false;
            }
            Catch that = (Catch) other;
            return experience == that.experience && ItemStack.areItemStacksEqual(loot, that.loot);
        }

        @Override
        public String toString() {
            return describe(loot) + " +" + experience + "xp";
        }
    }

    /**
     * Subclass of {@link Random} that mirrors Java's LCG exactly while exposing the raw 48-bit seed
     * without reflection, preserving {@link #nextGaussian()} internal cache state identically to vanilla.
     */
    static final class TrackedRandom extends Random {
        private long seed;

        TrackedRandom(long rawInternalSeed) {
            this.seed = rawInternalSeed & FishRandom.MASK;
        }

        @Override
        public synchronized void setSeed(long s) {
            this.seed = (s ^ FishRandom.MULTIPLIER) & FishRandom.MASK;
            super.setSeed(s);
        }

        @Override
        protected int next(int bits) {
            seed = (seed * FishRandom.MULTIPLIER + FishRandom.ADDEND) & FishRandom.MASK;
            return (int) (seed >>> (48 - bits));
        }

        long getRawSeed() {
            return seed;
        }

        Random copyForLoot() {
            return new Random(seed ^ FishRandom.MULTIPLIER);
        }
    }

    // endregion

    // region NETWORK DELAY ESTIMATION (PseudoGravity's CombinedMedianEM)

    /**
     * Taken from Earthcomputer's clientcommands / PseudoGravity:
     * https://gist.github.com/pseudogravity/294f12225c18bf319e4c1923dd664bd5
     */
    static final class CombinedMedianEM {
        static final ArrayList<ArrayList<Double>> data = new ArrayList<>();
        static double width = 50.0;
        static int begintime = -1000;
        static int endtime = 1000;

        static double packetlossrate = 0.2;
        static double maxpacketlossrate = 0.5;
        static double minpacketlossrate = 0.01;
        static double mu = 0.0;
        static double sigma = 500.0;
        static double maxsigma = 1000.0;
        static double minsigma = 10.0;

        static void reset() {
            data.clear();
            mu = 0.0;
            sigma = 500.0;
            packetlossrate = 0.2;
        }

        static void run() {
            if (data.isEmpty() || endtime <= begintime) {
                return;
            }
            ArrayList<Double> droprate = new ArrayList<>(data.size());
            for (ArrayList<Double> sample : data) {
                droprate.add(Math.max(1e-6, sample.size() * width / (endtime - begintime)));
            }

            ArrayList<Double> times = new ArrayList<>();
            for (int i = begintime; i <= endtime; i += 10) {
                times.add(i * 1.0);
            }

            double besttime = mu;
            double bestscore = Double.MAX_VALUE;
            for (double time : times) {
                double score = 0.0;
                for (int i = 0; i < data.size(); i++) {
                    ArrayList<Double> sample = data.get(i);
                    double lambda = droprate.get(i) / width;
                    double bestsubscore = Double.MAX_VALUE;
                    for (Double x : sample) {
                        double absdev = Math.abs(x - time);
                        absdev = (1.0 - Math.exp(-lambda * absdev)) / lambda;
                        if (absdev < bestsubscore) {
                            bestsubscore = absdev;
                        }
                    }
                    score += bestsubscore;
                }
                if (score < bestscore) {
                    bestscore = score;
                    besttime = time;
                }
            }

            mu = besttime;
            sigma = Math.max(Math.min(bestscore / data.size(), maxsigma), minsigma);

            // Single EM refinement step (with NaN/zero-mass guards)
            ArrayList<ArrayList<Double>> masses = new ArrayList<>(data.size());
            for (int i = 0; i < data.size(); i++) {
                ArrayList<Double> sample = data.get(i);
                double sum = 0.0;
                for (double x : sample) {
                    sum += mass(x);
                }
                double pXandNorm = Math.min(sum, 1.0) * (1.0 - packetlossrate);
                double pXandUnif = droprate.get(i) * packetlossrate;
                double denom = pXandNorm + pXandUnif;
                double pNorm = denom > 0.0 ? (pXandNorm / denom) : 0.0;

                ArrayList<Double> massList = new ArrayList<>(sample.size());
                for (double x : sample) {
                    massList.add(sum > 0.0 ? (mass(x) / sum * pNorm) : 0.0);
                }
                masses.add(massList);
            }

            double weightedsum = 0.0;
            double sumofweights = 0.0;
            for (int i = 0; i < data.size(); i++) {
                ArrayList<Double> sample = data.get(i);
                ArrayList<Double> massList = masses.get(i);
                for (int j = 0; j < sample.size(); j++) {
                    weightedsum += sample.get(j) * massList.get(j);
                    sumofweights += massList.get(j);
                }
            }
            if (sumofweights <= 1e-12) {
                return;
            }
            double muNext = weightedsum / sumofweights;

            double weightedsumofsq = 0.0;
            for (int i = 0; i < data.size(); i++) {
                ArrayList<Double> sample = data.get(i);
                ArrayList<Double> massList = masses.get(i);
                for (int j = 0; j < sample.size(); j++) {
                    double diff = sample.get(j) - muNext;
                    weightedsumofsq += diff * diff * massList.get(j);
                }
            }
            double sigmaNext = Math.sqrt(weightedsumofsq / sumofweights);
            sigmaNext = Math.max(Math.min(sigmaNext, maxsigma), minsigma);

            double packetlossrateNext = (data.size() - sumofweights) / data.size();
            packetlossrateNext = Math.max(Math.min(packetlossrateNext, maxpacketlossrate), minpacketlossrate);

            if (Double.isFinite(muNext) && Double.isFinite(sigmaNext)) {
                mu = muNext;
                sigma = sigmaNext;
                packetlossrate = packetlossrateNext;
            }
        }

        static double mass(double x) {
            double pdf = 1.0 / (sigma * Math.sqrt(2.0 * Math.PI)) * Math.exp(-Math.pow((x - mu) / sigma, 2.0) / 2.0);
            return Math.min(pdf * width, 1.0);
        }
    }

    // endregion

    // region EXACT 1.12.2 FISHING BOBBER SIMULATION

    /**
     * Minimal side-effect-free Entity used solely for World collision/water acceleration queries,
     * so we never mutate {@code player.fishEntity} or allocate extra bobbers.
     */
    private static final class DummyBobberEntity extends Entity {
        DummyBobberEntity(World worldIn) {
            super(worldIn);
            this.setSize(0.25F, 0.25F);
        }

        @Override
        protected void entityInit() {
        }

        @Override
        protected void readEntityFromNBT(NBTTagCompound compound) {
        }

        @Override
        protected void writeEntityToNBT(NBTTagCompound compound) {
        }

        @Override
        protected boolean canTriggerWalking() {
            return false;
        }
    }

    private static final class SimulatedFishingBobber {
        private static final float WIDTH = 0.25F;
        private static final float HEIGHT = 0.25F;

        private final World world;
        private final EntityPlayerSP angler;
        private final DummyBobberEntity dummy;
        private final TrackedRandom rand;
        private final int lureSpeed;
        private final float totalLuck;

        double posX, posY, posZ;
        double motionX, motionY, motionZ;
        private AxisAlignedBB boundingBox;

        private boolean firstUpdate = true;
        private boolean inWater = false;
        private boolean inGround = false;
        private boolean onGround = false;
        private boolean collidedHorizontally = false;
        private int ticksInAir = 0;

        private BobberState bobberState = BobberState.FLYING;
        private int ticksCatchable = 0;
        private int ticksCaughtDelay = 0;
        private int ticksCatchableDelay = 0;
        private float fishApproachAngle = 0.0F;

        float lastSplashPitch = Float.NaN;
        String failedReason = null;

        SimulatedFishingBobber(World world, EntityPlayerSP angler, long seedBeforeUuid, ItemStack tool, Vec3d pos, Vec3d velocity) {
            this.world = world;
            this.angler = angler;
            this.dummy = new DummyBobberEntity(world);
            this.rand = new TrackedRandom(seedBeforeUuid);

            // Mirror Entity constructor: MathHelper.getRandomUUID(this.rand)
            MathHelper.getRandomUUID(this.rand);
            // Mirror EntityFishHook.shoot(): 3x this.rand.nextGaussian()
            // Preserves haveNextNextGaussian + nextNextGaussian for the first fishApproachAngle call!
            this.rand.nextGaussian();
            this.rand.nextGaussian();
            this.rand.nextGaussian();

            this.lureSpeed = EnchantmentHelper.getFishingSpeedBonus(tool);
            this.totalLuck = EnchantmentHelper.getFishingLuckBonus(tool) + angler.getLuck();

            this.posX = pos.x;
            this.posY = pos.y;
            this.posZ = pos.z;
            this.motionX = velocity.x;
            this.motionY = velocity.y;
            this.motionZ = velocity.z;
            updateBoundingBox();
        }

        private void updateBoundingBox() {
            float halfW = WIDTH / 2.0F;
            this.boundingBox = new AxisAlignedBB(
                    posX - halfW, posY, posZ - halfW,
                    posX + halfW, posY + HEIGHT, posZ + halfW);
        }

        boolean canCatchFish() {
            return ticksCatchable > 0;
        }

        /**
         * Returns true if a collidable block sits directly above the water surface over the bobber
         * (e.g. lily pad, glass, slab, trapdoor, solid block) low enough to keep posY inside water.
         */
        boolean isUnderBlock() {
            int x = MathHelper.floor(posX);
            int y = MathHelper.floor(posY);
            int z = MathHelper.floor(posZ);
            if (world.getBlockState(new BlockPos(x, y, z)).getMaterial() != Material.WATER
                    && world.getBlockState(new BlockPos(x, y - 1, z)).getMaterial() == Material.WATER) {
                y--;
            }
            while (world.getBlockState(new BlockPos(x, y + 1, z)).getMaterial() == Material.WATER) {
                y++;
            }
            AxisAlignedBB ceilingProbe = new AxisAlignedBB(
                    posX - WIDTH / 2.0D, y + 1.0D, posZ - WIDTH / 2.0D,
                    posX + WIDTH / 2.0D, y + 1.0D + HEIGHT, posZ + WIDTH / 2.0D);
            return !world.getCollisionBoxes(dummy, ceilingProbe).isEmpty();
        }

        List<Catch> generateLoot() {
            Random lootRand = rand.copyForLoot();
            LootTable table = getFishingLootTable();
            LootContext context = new LootContext(totalLuck, null, cachedLootTables, null, null, null);
            List<ItemStack> items = table.generateLootForPools(lootRand, context);
            List<Catch> catches = new ArrayList<>(items.size());
            for (ItemStack item : items) {
                catches.add(new Catch(item, lootRand.nextInt(6) + 1));
            }
            return catches;
        }

        /**
         * Exact line-for-line mirror of 1.12.2 {@link EntityFishHook#onUpdate()} + {@link Entity#onEntityUpdate()}.
         */
        void tick() {
            // super.onUpdate() -> onEntityUpdate() -> handleWaterMovement()
            handleWaterMovement();
            this.firstUpdate = false;

            if (this.inGround) {
                this.failedReason = "bobber hit ground";
                return;
            }

            float f = 0.0F;
            BlockPos blockpos = new BlockPos(posX, posY, posZ);
            IBlockState iblockstate = world.getBlockState(blockpos);

            if (iblockstate.getMaterial() == Material.WATER) {
                f = BlockLiquid.getBlockLiquidHeight(iblockstate, world, blockpos);
            }

            if (bobberState == BobberState.FLYING) {
                if (f > 0.0F) {
                    motionX *= 0.3D;
                    motionY *= 0.2D;
                    motionZ *= 0.3D;
                    bobberState = BobberState.BOBBING;
                    return; // vanilla returns early here!
                }

                checkCollision();
                if (failedReason != null) {
                    return;
                }

                if (!inGround && !onGround && !collidedHorizontally) {
                    ++ticksInAir;
                } else {
                    ticksInAir = 0;
                    motionX = 0.0D;
                    motionY = 0.0D;
                    motionZ = 0.0D;
                    failedReason = "bobber landed on block";
                    return;
                }
            } else if (bobberState == BobberState.BOBBING) {
                motionX *= 0.9D;
                motionZ *= 0.9D;
                double d0 = posY + motionY - (double) blockpos.getY() - (double) f;
                if (Math.abs(d0) < 0.01D) {
                    d0 += Math.signum(d0) * 0.1D;
                }
                motionY -= d0 * (double) rand.nextFloat() * 0.2D;

                if (f > 0.0F) {
                    catchingFish(blockpos);
                } else if (requireUnderBlock) {
                    failedReason = "bobber popped out of water (trap it under a lily pad or block)";
                    return;
                }
            }

            if (iblockstate.getMaterial() != Material.WATER) {
                motionY -= 0.03D;
            }

            move(motionX, motionY, motionZ);
            motionX *= 0.92D;
            motionY *= 0.92D;
            motionZ *= 0.92D;
            updateBoundingBox();
        }

        private void handleWaterMovement() {
            dummy.motionX = motionX;
            dummy.motionY = motionY;
            dummy.motionZ = motionZ;
            AxisAlignedBB waterBox = boundingBox.grow(0.0D, -0.4000000059604645D, 0.0D).shrink(0.001D);
            boolean touching = world.handleMaterialAcceleration(waterBox, Material.WATER, dummy);
            motionX = dummy.motionX;
            motionY = dummy.motionY;
            motionZ = dummy.motionZ;

            if (touching) {
                if (!inWater && !firstUpdate) {
                    doWaterSplashEffect();
                }
                inWater = true;
            } else {
                if (inWater && bobberState == BobberState.BOBBING) {
                    failedReason = "bobber left water";
                }
                inWater = false;
            }
        }

        /**
         * Exact 1.12.2 {@link Entity#doWaterSplashEffect()}: consumes 32 nextFloat() calls for width=0.25F.
         */
        private void doWaterSplashEffect() {
            // playSound pitch
            rand.nextFloat();
            rand.nextFloat();
            // WATER_BUBBLE loop: (float)i < 1.0F + 0.25F * 20.0F -> 6 iterations * 3 nextFloat()
            for (int i = 0; (float) i < 1.0F + WIDTH * 20.0F; ++i) {
                rand.nextFloat();
                rand.nextFloat();
                rand.nextFloat();
            }
            // WATER_SPLASH loop: 6 iterations * 2 nextFloat()
            for (int j = 0; (float) j < 1.0F + WIDTH * 20.0F; ++j) {
                rand.nextFloat();
                rand.nextFloat();
            }
        }

        private void checkCollision() {
            Vec3d start = new Vec3d(posX, posY, posZ);
            Vec3d end = new Vec3d(posX + motionX, posY + motionY, posZ + motionZ);
            RayTraceResult blockHit = world.rayTraceBlocks(start, end, false, true, false);
            if (blockHit != null) {
                end = new Vec3d(blockHit.hitVec.x, blockHit.hitVec.y, blockHit.hitVec.z);
            }

            Entity hitEntity = null;
            EntityFishHook realBobber = angler.fishEntity;
            List<Entity> entities = world.getEntitiesWithinAABBExcludingEntity(
                    dummy, boundingBox.expand(motionX, motionY, motionZ).grow(1.0D));
            double bestDistSq = 0.0D;
            for (Entity entity : entities) {
                if (entity == realBobber) {
                    continue;
                }
                boolean canBeHooked = entity.canBeCollidedWith() || entity instanceof EntityItem;
                if (canBeHooked && (entity != angler || ticksInAir >= 5)) {
                    AxisAlignedBB entityBB = entity.getEntityBoundingBox().grow(0.30000001192092896D);
                    RayTraceResult intercept = entityBB.calculateIntercept(start, end);
                    if (intercept != null) {
                        double distSq = start.squareDistanceTo(intercept.hitVec);
                        if (distSq < bestDistSq || bestDistSq == 0.0D) {
                            hitEntity = entity;
                            bestDistSq = distSq;
                        }
                    }
                }
            }

            if (hitEntity != null) {
                failedReason = "bobber hooked entity";
            } else if (blockHit != null && blockHit.typeOfHit != RayTraceResult.Type.MISS) {
                inGround = true;
                failedReason = "bobber hit block";
            }
        }

        private void move(double x, double y, double z) {
            double origX = x;
            double origY = y;
            double origZ = z;

            List<AxisAlignedBB> boxes = world.getCollisionBoxes(dummy, boundingBox.expand(x, y, z));
            if (y != 0.0D) {
                for (int i = 0, len = boxes.size(); i < len; i++) {
                    y = boxes.get(i).calculateYOffset(boundingBox, y);
                }
                boundingBox = boundingBox.offset(0.0D, y, 0.0D);
            }
            if (x != 0.0D) {
                for (int i = 0, len = boxes.size(); i < len; i++) {
                    x = boxes.get(i).calculateXOffset(boundingBox, x);
                }
                if (x != 0.0D) {
                    boundingBox = boundingBox.offset(x, 0.0D, 0.0D);
                }
            }
            if (z != 0.0D) {
                for (int i = 0, len = boxes.size(); i < len; i++) {
                    z = boxes.get(i).calculateZOffset(boundingBox, z);
                }
                if (z != 0.0D) {
                    boundingBox = boundingBox.offset(0.0D, 0.0D, z);
                }
            }

            posX = (boundingBox.minX + boundingBox.maxX) / 2.0D;
            posY = boundingBox.minY;
            posZ = (boundingBox.minZ + boundingBox.maxZ) / 2.0D;

            collidedHorizontally = origX != x || origZ != z;
            boolean collidedVertically = origY != y;
            onGround = collidedVertically && origY < 0.0D;

            if (origX != x) {
                motionX = 0.0D;
            }
            if (origZ != z) {
                motionZ = 0.0D;
            }
            if (origY != y) {
                BlockPos belowPos = new BlockPos(MathHelper.floor(posX), MathHelper.floor(posY - 0.20000000298023224D), MathHelper.floor(posZ));
                IBlockState belowState = world.getBlockState(belowPos);
                if (belowState.getMaterial() == Material.AIR) {
                    IBlockState lower = world.getBlockState(belowPos.down());
                    Block b = lower.getBlock();
                    if (b instanceof net.minecraft.block.BlockFence || b instanceof net.minecraft.block.BlockWall
                            || b instanceof net.minecraft.block.BlockFenceGate) {
                        belowState = lower;
                    }
                }
                dummy.motionY = motionY;
                belowState.getBlock().onLanded(world, dummy);
                motionY = dummy.motionY;
            }

            if (world.isFlammableWithin(boundingBox.shrink(0.001D))) {
                failedReason = "bobber hit fire/lava";
            }
        }

        /**
         * Exact line-for-line mirror of 1.12.2 {@link EntityFishHook#catchingFish(BlockPos)}.
         */
        private void catchingFish(BlockPos pos) {
            int i = 1;
            BlockPos above = pos.up();

            if (rand.nextFloat() < 0.25F && world.isRainingAt(above)) {
                ++i;
            }
            if (rand.nextFloat() < 0.5F && !world.canSeeSky(above)) {
                --i;
            }

            if (ticksCatchable > 0) {
                --ticksCatchable;
                if (ticksCatchable <= 0) {
                    ticksCaughtDelay = 0;
                    ticksCatchableDelay = 0;
                } else {
                    motionY -= 0.2D * (double) rand.nextFloat() * (double) rand.nextFloat();
                }
            } else if (ticksCatchableDelay > 0) {
                ticksCatchableDelay -= i;
                if (ticksCatchableDelay > 0) {
                    fishApproachAngle = (float) ((double) fishApproachAngle + rand.nextGaussian() * 4.0D);
                    float f = fishApproachAngle * 0.017453292F;
                    float f1 = MathHelper.sin(f);
                    float f2 = MathHelper.cos(f);
                    double d0 = posX + (double) (f1 * (float) ticksCatchableDelay * 0.1F);
                    double d1 = (double) ((float) MathHelper.floor(boundingBox.minY) + 1.0F);
                    double d2 = posZ + (double) (f2 * (float) ticksCatchableDelay * 0.1F);
                    IBlockState state = world.getBlockState(new BlockPos(d0, d1 - 1.0D, d2));
                    if (state.getMaterial() == Material.WATER) {
                        rand.nextFloat(); // < 0.15F check for WATER_BUBBLE particle
                    }
                } else {
                    motionY = (double) (-0.4F * MathHelper.nextFloat(rand, 0.6F, 1.0F));
                    lastSplashPitch = 1.0F + (rand.nextFloat() - rand.nextFloat()) * 0.4F;
                    ticksCatchable = MathHelper.getInt(rand, 20, 40);
                }
            } else if (ticksCaughtDelay > 0) {
                ticksCaughtDelay -= i;
                float f5 = 0.15F;
                if (ticksCaughtDelay < 20) {
                    f5 = (float) ((double) f5 + (double) (20 - ticksCaughtDelay) * 0.05D);
                } else if (ticksCaughtDelay < 40) {
                    f5 = (float) ((double) f5 + (double) (40 - ticksCaughtDelay) * 0.02D);
                } else if (ticksCaughtDelay < 60) {
                    f5 = (float) ((double) f5 + (double) (60 - ticksCaughtDelay) * 0.01D);
                }

                if (rand.nextFloat() < f5) {
                    float f6 = MathHelper.nextFloat(rand, 0.0F, 360.0F) * 0.017453292F;
                    float f7 = MathHelper.nextFloat(rand, 25.0F, 60.0F);
                    double d4 = posX + (double) (MathHelper.sin(f6) * f7 * 0.1F);
                    double d5 = (double) ((float) MathHelper.floor(boundingBox.minY) + 1.0F);
                    double d6 = posZ + (double) (MathHelper.cos(f6) * f7 * 0.1F);
                    // Vanilla 1.12.2 explicitly casts d4, d5, d6 with (int) truncation here!
                    IBlockState state = world.getBlockState(new BlockPos((int) d4, (int) d5 - 1, (int) d6));
                    if (state.getMaterial() == Material.WATER) {
                        rand.nextInt(2);
                    }
                }

                if (ticksCaughtDelay <= 0) {
                    fishApproachAngle = MathHelper.nextFloat(rand, 0.0F, 360.0F);
                    ticksCatchableDelay = MathHelper.getInt(rand, 20, 80);
                }
            } else {
                ticksCaughtDelay = MathHelper.getInt(rand, 100, 600);
                ticksCaughtDelay -= lureSpeed * 20 * 5;
            }
        }

        private enum BobberState {
            FLYING,
            BOBBING
        }
    }

    // endregion
}
