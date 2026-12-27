package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.List;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;

public class PingCommand extends ClientCommand {
    public PingCommand() {
        super("cping", "/cping [player]");
    }

    @Override
    public void run(String[] args) {
        Minecraft mc = Minecraft.getMinecraft();
        NetworkPlayerInfo info = args.length == 0 ? mc.player.connection.getPlayerInfo(mc.player.getUniqueID())
                : mc.player.connection.getPlayerInfo(args[0]);
        if (info == null) {
            throw new CommandError("No such player in the player list");
        }
        Chat.print(info.getGameProfile().getName() + ": " + info.getResponseTime() + " ms");
    }

    @Override
    public List<String> complete(String[] args) {
        List<String> names = new ArrayList<>();
        for (NetworkPlayerInfo info : Minecraft.getMinecraft().player.connection.getPlayerInfoMap()) {
            names.add(info.getGameProfile().getName());
        }
        return names;
    }
}
