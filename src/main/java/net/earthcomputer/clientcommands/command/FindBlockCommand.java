package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public class FindBlockCommand extends ClientCommand {
    public FindBlockCommand() {
        super("cfindblock", "/cfindblock <block> [data|*] [radius 0-128]");
    }

    @Override
    public void run(String[] args) {
        if (args.length < 1 || args.length > 3) {
            throw wrongUsage();
        }
        Block block = Block.getBlockFromName(args[0]);
        if (block == null) {
            throw new CommandError("Unknown block " + args[0]);
        }
        int data;
        int radius;
        try {
            data = args.length < 2 || args[1].equals("*") ? -1 : Integer.parseInt(args[1]);
            radius = args.length < 3 ? 128 : Math.max(0, Math.min(128, Integer.parseInt(args[2])));
        } catch (NumberFormatException e) {
            throw wrongUsage();
        }
        World world = Minecraft.getMinecraft().world;
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        BlockPos center = new BlockPos(player);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos best = null;
        double bestDistance = (double) radius * radius;
        for (int cx = (center.getX() - radius) >> 4; cx <= (center.getX() + radius) >> 4; cx++) {
            for (int cz = (center.getZ() - radius) >> 4; cz <= (center.getZ() + radius) >> 4; cz++) {
                if (world.getChunkFromChunkCoords(cx, cz).isEmpty()) {
                    continue;
                }
                for (int y = Math.max(0, center.getY() - radius); y <= Math.min(255, center.getY() + radius); y++) {
                    for (int x = cx << 4; x < (cx << 4) + 16; x++) {
                        for (int z = cz << 4; z < (cz << 4) + 16; z++) {
                            double distance = center.distanceSq(x, y, z);
                            if (distance > bestDistance) {
                                continue;
                            }
                            IBlockState state = world.getBlockState(pos.setPos(x, y, z));
                            if (state.getBlock() == block && (data < 0 || block.getMetaFromState(state) == data)) {
                                best = new BlockPos(x, y, z);
                                bestDistance = distance;
                            }
                        }
                    }
                }
            }
        }
        if (best == null) {
            throw new CommandError("No such block found");
        }
        Chat.printPos("Closest match is at ", best, String.format(", %.1f blocks away", Math.sqrt(bestDistance)));
    }

    @Override
    public List<String> complete(String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            for (ResourceLocation name : Block.REGISTRY.getKeys()) {
                options.add(name.toString().replace("minecraft:", ""));
            }
        }
        return options;
    }
}
