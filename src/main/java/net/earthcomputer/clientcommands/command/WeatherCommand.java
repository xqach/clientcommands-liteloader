package net.earthcomputer.clientcommands.command;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.network.play.server.SPacketChangeGameState;
import net.minecraft.world.World;

public class WeatherCommand extends ClientCommand {
    private static volatile boolean mocking;
    private static float rain, thunder;
    private static volatile float serverRain, serverThunder;

    public WeatherCommand() {
        super("cweather", "/cweather [info|mock <clear|rain|thunder>|unmock]");
    }

    /** Returns false to keep a weather packet from the game while mocking. */
    public static boolean allow(SPacketChangeGameState packet) {
        int id = packet.getGameState();
        if (!mocking || (id != 1 && id != 2 && id != 7 && id != 8)) {
            return true;
        }
        if (id == 7) {
            serverRain = packet.getValue();
        } else if (id == 8) {
            serverThunder = packet.getValue();
        }
        return false;
    }

    public static void tick(World world) {
        if (world == null) {
            mocking = false;
        } else if (mocking) {
            apply(world, rain, thunder);
        }
    }

    private static void apply(World world, float rainStrength, float thunderStrength) {
        world.setRainStrength(rainStrength);
        world.setThunderStrength(thunderStrength);
        world.getWorldInfo().setRaining(rainStrength > 0);
        world.getWorldInfo().setThundering(thunderStrength > 0);
    }

    @Override
    public void run(String[] args) {
        World world = Minecraft.getMinecraft().world;
        String mode = args.length == 0 ? "info" : args[0];
        if (mode.equals("info")) {
            Chat.print(world.getThunderStrength(1) > 0 ? "Thunder" : world.getRainStrength(1) > 0 ? "Rain" : "Clear");
        } else if (mode.equals("unmock")) {
            if (mocking) {
                mocking = false;
                apply(world, serverRain, serverThunder);
            }
            Chat.print("Showing the server's weather again");
        } else if (mode.equals("mock") && args.length == 2
                && Arrays.asList("clear", "rain", "thunder").contains(args[1])) {
            if (!mocking) {
                serverRain = world.getRainStrength(1);
                serverThunder = world.getThunderStrength(1);
            }
            rain = args[1].equals("clear") ? 0 : 1;
            thunder = args[1].equals("thunder") ? 1 : 0;
            mocking = true;
            apply(world, rain, thunder);
            Chat.print("Weather set to " + args[1] + " on your screen only");
        } else {
            throw wrongUsage();
        }
    }

    @Override
    public List<String> complete(String[] args) {
        if (args.length == 1) {
            return Arrays.asList("info", "mock", "unmock");
        }
        if (args.length == 2 && args[0].equals("mock")) {
            return Arrays.asList("clear", "rain", "thunder");
        }
        return Collections.emptyList();
    }
}
