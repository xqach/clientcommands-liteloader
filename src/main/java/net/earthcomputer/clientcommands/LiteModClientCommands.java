package net.earthcomputer.clientcommands;

import java.io.File;
import java.util.Arrays;
import java.util.List;

import com.mumfrey.liteloader.OutboundChatFilter;
import com.mumfrey.liteloader.PacketHandler;
import com.mumfrey.liteloader.Tickable;

import net.earthcomputer.clientcommands.command.CommandManager;
import net.earthcomputer.clientcommands.command.ReplyCommand;
import net.earthcomputer.clientcommands.command.TimeCommand;
import net.earthcomputer.clientcommands.command.WeatherCommand;
import net.earthcomputer.clientcommands.cracker.EnchantCracker;
import net.earthcomputer.clientcommands.fishing.FishingPredictor;
import net.earthcomputer.clientcommands.task.TaskManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.INetHandler;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.SPacketChangeGameState;
import net.minecraft.network.play.server.SPacketChat;
import net.minecraft.network.play.server.SPacketSoundEffect;
import net.minecraft.network.play.server.SPacketSpawnObject;
import net.minecraft.network.play.server.SPacketTimeUpdate;

public class LiteModClientCommands implements OutboundChatFilter, Tickable, PacketHandler {
    private boolean wasInWorld;

    @Override
    public String getName() {
        return "Client Commands";
    }

    @Override
    public String getVersion() {
        return "0.10.0";
    }

    @Override
    public void init(File configPath) {
    }

    @Override
    public void upgradeSettings(String version, File configPath, File oldConfigPath) {
    }

    @Override
    public List<Class<? extends Packet<?>>> getHandledPackets() {
        return Arrays.<Class<? extends Packet<?>>>asList(SPacketSpawnObject.class, SPacketTimeUpdate.class,
                SPacketChangeGameState.class, SPacketChat.class, SPacketSoundEffect.class);
    }

    /** Returning true lets the game handle the packet as usual. */
    @Override
    public boolean handlePacket(INetHandler netHandler, Packet<?> packet) {
        if (packet instanceof SPacketSpawnObject) {
            EnchantCracker.onSpawnObject((SPacketSpawnObject) packet);
            FishingPredictor.onSpawnObject((SPacketSpawnObject) packet);
        } else if (packet instanceof SPacketSoundEffect) {
            FishingPredictor.onSound((SPacketSoundEffect) packet);
        } else if (packet instanceof SPacketChat) {
            ReplyCommand.onChat(((SPacketChat) packet).getChatComponent());
        } else if (packet instanceof SPacketTimeUpdate) {
            return !TimeCommand.mocking;
        } else if (packet instanceof SPacketChangeGameState) {
            return WeatherCommand.allow((SPacketChangeGameState) packet);
        }
        return true;
    }

    @Override
    public boolean onSendChatMessage(String message) {
        if (message.startsWith("/give ")) {
            EnchantCracker.reset("/give");
        }
        return !CommandManager.execute(message);
    }

    @Override
    public void onTick(Minecraft minecraft, float partialTicks, boolean inGame, boolean clock) {
        boolean inWorld = minecraft.world != null;
        if (wasInWorld && !inWorld) {
            TaskManager.abortTasks();
            TempRules.reset();
            EnchantCracker.reset();
        }
        wasInWorld = inWorld;
        if (clock) {
            Relogger.tick(minecraft);
            inWorld = minecraft.world != null;
        }
        if (clock) {
            GhostBlockFix.tick(minecraft);
            Startup.tick(minecraft);
            FishingPredictor.tick(minecraft);
            TimeCommand.tick(minecraft.world);
            WeatherCommand.tick(minecraft.world);
        }
        if (inWorld && clock) {
            EnchantCracker.tick(minecraft);
            TaskManager.tick();
        }
    }
}
