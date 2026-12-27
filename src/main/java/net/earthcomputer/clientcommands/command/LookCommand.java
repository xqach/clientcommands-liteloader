package net.earthcomputer.clientcommands.command;

import java.util.Arrays;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.MathHelper;

public class LookCommand extends ClientCommand {
    public LookCommand() {
        super("clook", "/clook <block x y z|angles yaw pitch|cardinal direction>");
    }

    @Override
    public void run(String[] args) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        if (args.length == 4 && args[0].equals("block")) {
            double dx = Math.floor(number(args[1], player.posX)) + 0.5 - player.posX;
            double dy = Math.floor(number(args[2], player.posY)) + 0.5 - (player.posY + player.getEyeHeight());
            double dz = Math.floor(number(args[3], player.posZ)) + 0.5 - player.posZ;
            look(Math.toDegrees(Math.atan2(dz, dx)) - 90,
                    -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
        } else if (args.length == 3 && args[0].equals("angles")) {
            look(number(args[1], player.rotationYaw), number(args[2], player.rotationPitch));
        } else if (args.length == 2 && args[0].equals("cardinal")) {
            EnumFacing side = EnumFacing.byName(args[1]);
            if (side == null) {
                throw wrongUsage();
            }
            if (side == EnumFacing.UP || side == EnumFacing.DOWN) {
                look(player.rotationYaw, side == EnumFacing.UP ? -90 : 90);
            } else {
                look(side.getHorizontalAngle(), 0);
            }
        } else {
            throw wrongUsage();
        }
    }

    private double number(String text, double base) {
        try {
            if (text.startsWith("~")) {
                return base + (text.length() == 1 ? 0 : Double.parseDouble(text.substring(1)));
            }
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw wrongUsage();
        }
    }

    private static void look(double yaw, double pitch) {
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        player.rotationYaw = MathHelper.wrapDegrees((float) yaw);
        player.rotationPitch = MathHelper.clamp((float) pitch, -90, 90);
    }

    @Override
    public List<String> complete(String[] args) {
        if (args.length == 1) {
            return Arrays.asList("block", "angles", "cardinal");
        }
        if (args.length == 2 && args[0].equals("cardinal")) {
            return Arrays.asList("north", "south", "east", "west", "up", "down");
        }
        return super.complete(args);
    }
}
