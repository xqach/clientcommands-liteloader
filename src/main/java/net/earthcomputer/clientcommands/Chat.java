package net.earthcomputer.clientcommands;

import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.event.ClickEvent;

public final class Chat {
    public static void print(String text) {
        Minecraft.getMinecraft().ingameGUI.getChatGUI().printChatMessage(new TextComponentString(text));
    }

    /** Prints a line with coordinates that you can click to look at them. */
    public static void printPos(String before, BlockPos pos, String after) {
        TextComponentString coords = new TextComponentString(pos.getX() + " " + pos.getY() + " " + pos.getZ());
        coords.getStyle().setUnderlined(true);
        coords.getStyle().setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                "/clook block " + pos.getX() + " " + pos.getY() + " " + pos.getZ()));
        TextComponentString line = new TextComponentString(before);
        line.appendSibling(coords).appendSibling(new TextComponentString(after));
        Minecraft.getMinecraft().ingameGUI.getChatGUI().printChatMessage(line);
    }

    public static void error(String text) {
        print("\u00a7c" + text);
    }
}
