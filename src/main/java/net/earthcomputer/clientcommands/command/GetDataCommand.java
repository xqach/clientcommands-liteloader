package net.earthcomputer.clientcommands.command;

import java.util.Arrays;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.RayTraceResult;

public class GetDataCommand extends ClientCommand {
    public GetDataCommand() {
        super("cgetdata", "/cgetdata [copy]");
    }

    @Override
    public void run(String[] args) {
        Minecraft mc = Minecraft.getMinecraft();
        RayTraceResult hit = mc.objectMouseOver;
        NBTTagCompound data = null;
        if (hit != null && hit.typeOfHit == RayTraceResult.Type.ENTITY) {
            data = hit.entityHit.writeToNBT(new NBTTagCompound());
        } else if (hit != null && hit.typeOfHit == RayTraceResult.Type.BLOCK) {
            TileEntity tile = mc.world.getTileEntity(hit.getBlockPos());
            if (tile != null) {
                data = tile.writeToNBT(new NBTTagCompound());
            }
        }
        if (data == null) {
            throw new CommandError("Look at an entity or a block entity");
        }
        Chat.print(data.toString());
        if (args.length == 1 && args[0].equals("copy")) {
            GuiScreen.setClipboardString(data.toString());
            Chat.print("Copied to clipboard");
        }
    }

    @Override
    public List<String> complete(String[] args) {
        return args.length == 1 ? Arrays.asList("copy") : super.complete(args);
    }
}
