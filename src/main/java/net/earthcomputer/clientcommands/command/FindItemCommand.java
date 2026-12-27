package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.earthcomputer.clientcommands.task.LongTask;
import net.earthcomputer.clientcommands.task.TaskManager;
import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

public class FindItemCommand extends ClientCommand {
    private int total;

    public FindItemCommand() {
        super("cfinditem", "/cfinditem <item> [damage]");
    }

    @Override
    public void run(String[] args) {
        if (args.length < 1 || args.length > 2) {
            throw wrongUsage();
        }
        if (TaskManager.isBusy()) {
            throw new CommandError("A task is already running, use /cabort");
        }
        Item item = Item.getByNameOrId(args[0]);
        if (item == null) {
            throw new CommandError("Unknown item " + args[0]);
        }
        int damage;
        try {
            damage = args.length < 2 || args[1].equals("*") ? -1 : Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            throw wrongUsage();
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.player.isSneaking()) {
            throw new CommandError("Stop sneaking first");
        }
        total = 0;
        double reach = mc.playerController.getBlockReachDistance();
        BlockPos center = new BlockPos(mc.player);
        int r = (int) Math.ceil(reach) + 1;
        for (BlockPos pos : BlockPos.getAllInBox(center.add(-r, -r, -r), center.add(r, r + 2, r))) {
            double dy = pos.getY() + 0.5 - (mc.player.posY + mc.player.getEyeHeight());
            double dx = pos.getX() + 0.5 - mc.player.posX;
            double dz = pos.getZ() + 0.5 - mc.player.posZ;
            if (dx * dx + dy * dy + dz * dz <= reach * reach && isContainer(mc, pos)) {
                TaskManager.addLongTask(search(pos, item, damage));
            }
        }
        TaskManager.addLongTask(new LongTask() {
            @Override
            protected void taskTick() {
                Chat.print("Found " + total + " matching items in reach");
                setFinished();
            }
        });
    }

    private static boolean isContainer(Minecraft mc, BlockPos pos) {
        Block block = mc.world.getBlockState(pos).getBlock();
        if (block instanceof BlockChest) {
            // open each double chest only once
            return mc.world.getBlockState(pos.west()).getBlock() != block
                    && mc.world.getBlockState(pos.north()).getBlock() != block;
        }
        return block == Blocks.ENDER_CHEST || mc.world.getTileEntity(pos) instanceof IInventory;
    }

    private LongTask search(BlockPos pos, Item item, int damage) {
        return new LongTask() {
            private int waited;
            private int openFor;

            @Override
            public void start() {
                Minecraft mc = Minecraft.getMinecraft();
                EnumActionResult result = mc.playerController.processRightClickBlock(mc.player, mc.world, pos,
                        EnumFacing.UP, new Vec3d(pos), EnumHand.MAIN_HAND);
                if (result != EnumActionResult.SUCCESS) {
                    setFinished();
                }
            }

            @Override
            protected void taskTick() {
                EntityPlayerSP player = Minecraft.getMinecraft().player;
                if (player.openContainer == player.inventoryContainer) {
                    if (++waited > 40) {
                        setFinished();
                    }
                } else if (++openFor >= 3) {
                    int here = 0;
                    for (Slot slot : player.openContainer.inventorySlots) {
                        ItemStack stack = slot.getStack();
                        if (slot.inventory != player.inventory && stack.getItem() == item
                                && (damage < 0 || stack.getItemDamage() == damage)) {
                            here += stack.getCount();
                        }
                    }
                    if (here > 0) {
                        Chat.printPos(here + " found at ", pos, "");
                        total += here;
                    }
                    player.closeScreen();
                    setFinished();
                }
            }

            @Override
            public void cleanup() {
                EntityPlayerSP player = Minecraft.getMinecraft().player;
                if (player != null && player.openContainer != player.inventoryContainer) {
                    player.closeScreen();
                }
            }
        };
    }

    @Override
    public List<String> complete(String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            for (ResourceLocation name : Item.REGISTRY.getKeys()) {
                options.add(name.toString().replace("minecraft:", ""));
            }
        }
        return options;
    }
}
