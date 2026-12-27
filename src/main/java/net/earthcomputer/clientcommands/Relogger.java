package net.earthcomputer.clientcommands;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.server.integrated.IntegratedServer;

/** Leaves and rejoins, one step per tick so it never runs inside the chat screen. */
public final class Relogger {
    private static boolean requested;
    private static IntegratedServer stopping;

    public static void request() {
        requested = true;
    }

    public static void tick(Minecraft mc) {
        if (requested && mc.world != null) {
            requested = false;
            ServerData server = mc.getCurrentServerData();
            IntegratedServer local = mc.isSingleplayer() ? mc.getIntegratedServer() : null;
            if (local == null && server == null) {
                Chat.error("Cannot relog here");
                return;
            }
            mc.world.sendQuittingDisconnectingPacket();
            mc.loadWorld((WorldClient) null);
            if (local != null) {
                stopping = local;
                mc.displayGuiScreen(new GuiMainMenu());
            } else {
                mc.displayGuiScreen(new GuiConnecting(new GuiMainMenu(), mc, server));
            }
        } else if (stopping != null && stopping.isServerStopped()) {
            IntegratedServer old = stopping;
            stopping = null;
            mc.launchIntegratedServer(old.getFolderName(), old.getWorldName(), null);
        }
    }
}
