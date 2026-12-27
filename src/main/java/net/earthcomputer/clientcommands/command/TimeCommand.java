package net.earthcomputer.clientcommands.command;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.world.World;

public class TimeCommand extends ClientCommand {
    /** While true, time updates from the server are ignored. */
    public static volatile boolean mocking;
    private static long mockTime;
    private static World appliedTo;

    public TimeCommand() {
        super("ctime", "/ctime [daytime|day|gametime|mock <day|noon|night|midnight|ticks> [cycle]|unmock]");
    }

    public static void tick(World world) {
        if (world == null) {
            mocking = false;
            appliedTo = null;
        } else if (mocking && world != appliedTo) {
            appliedTo = world;
            world.setWorldTime(mockTime);
        }
    }

    @Override
    public void run(String[] args) {
        World world = Minecraft.getMinecraft().world;
        String mode = args.length == 0 ? "daytime" : args[0];
        if (mode.equals("daytime")) {
            long time = world.getWorldTime() % 24000;
            Chat.print(String.format("Time of day: %d (%02d:%02d)", time, (time / 1000 + 6) % 24,
                    time % 1000 * 60 / 1000));
        } else if (mode.equals("day")) {
            Chat.print("Day: " + world.getWorldTime() / 24000);
        } else if (mode.equals("gametime")) {
            Chat.print("Game time: " + world.getTotalWorldTime() + " ticks");
        } else if (mode.equals("unmock")) {
            mocking = false;
            Chat.print("Showing the server's time again");
        } else if (mode.equals("mock") && args.length >= 2) {
            long time;
            int named = Arrays.asList("day", "noon", "night", "midnight").indexOf(args[1]);
            if (named >= 0) {
                time = new long[] { 1000, 6000, 13000, 18000 }[named];
            } else if (args[1].matches("\\d{1,9}")) {
                time = Long.parseLong(args[1]);
            } else {
                throw wrongUsage();
            }
            boolean cycle = args.length > 2 && args[2].equals("true");
            // a negative time tells the client to stop the daylight cycle
            mockTime = cycle ? time : -Math.max(1, time);
            mocking = true;
            appliedTo = world;
            world.setWorldTime(mockTime);
            Chat.print("Time set to " + time + " on your screen only");
        } else {
            throw wrongUsage();
        }
    }

    @Override
    public List<String> complete(String[] args) {
        if (args.length == 1) {
            return Arrays.asList("daytime", "day", "gametime", "mock", "unmock");
        }
        if (args.length == 2 && args[0].equals("mock")) {
            return Arrays.asList("day", "noon", "night", "midnight");
        }
        return Collections.emptyList();
    }
}
