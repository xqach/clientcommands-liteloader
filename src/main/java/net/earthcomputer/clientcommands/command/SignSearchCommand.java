package net.earthcomputer.clientcommands.command;

import java.util.Locale;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.text.ITextComponent;

public class SignSearchCommand extends ClientCommand {
    public SignSearchCommand() {
        super("csignsearch", "/csignsearch <text>");
    }

    @Override
    public void run(String[] args) {
        if (args.length == 0) {
            throw wrongUsage();
        }
        String wanted = String.join(" ", args).toLowerCase(Locale.ROOT);
        int count = 0;
        for (TileEntity tile : Minecraft.getMinecraft().world.loadedTileEntityList) {
            if (!(tile instanceof TileEntitySign)) {
                continue;
            }
            StringBuilder text = new StringBuilder();
            for (ITextComponent line : ((TileEntitySign) tile).signText) {
                text.append(line.getUnformattedText()).append(' ');
            }
            if (text.toString().toLowerCase(Locale.ROOT).contains(wanted)) {
                Chat.printPos("Sign at ", tile.getPos(), ": " + text.toString().trim());
                count++;
            }
        }
        Chat.print(count + " signs found in loaded chunks");
    }
}
