package net.earthcomputer.clientcommands.command;

import java.util.Arrays;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;

public class PosCommand extends ClientCommand {
    public PosCommand() {
        super("cpos", "/cpos [nether|overworld] [x z]");
    }

    @Override
    public void run(String[] args) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        boolean named = args.length > 0 && (args[0].equals("nether") || args[0].equals("overworld"));
        int first = named ? 1 : 0;
        boolean toNether = named ? args[0].equals("nether") : player.dimension != -1;
        double x = player.posX;
        double z = player.posZ;
        if (args.length == first + 2) {
            try {
                x = Double.parseDouble(args[first]);
                z = Double.parseDouble(args[first + 1]);
            } catch (NumberFormatException e) {
                throw wrongUsage();
            }
        } else if (args.length != first) {
            throw wrongUsage();
        }
        double scale = toNether ? 0.125 : 8;
        Chat.print((toNether ? "Nether: " : "Overworld: ") + (long) Math.floor(x * scale) + " "
                + (long) Math.floor(z * scale));
    }

    @Override
    public List<String> complete(String[] args) {
        return args.length == 1 ? Arrays.asList("nether", "overworld") : super.complete(args);
    }
}
