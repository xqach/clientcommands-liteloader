package net.earthcomputer.clientcommands.command;

import net.minecraft.client.Minecraft;

public class ShrugCommand extends ClientCommand {
    public ShrugCommand() {
        super("cshrug", "/cshrug [message]");
    }

    @Override
    public void run(String[] args) {
        String text = String.join(" ", args);
        Minecraft.getMinecraft().player
                .sendChatMessage((text.isEmpty() ? "" : text + " ") + "\u00af\\_(\u30c4)_/\u00af");
    }
}
