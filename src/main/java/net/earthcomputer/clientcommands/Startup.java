package net.earthcomputer.clientcommands;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;

/** Commands from config/clientcommands-startup.txt, run shortly after joining a world. */
public final class Startup {
    private static List<String> commands;
    private static int ticks;

    private static File file() {
        return new File(Minecraft.getMinecraft().mcDataDir, "config/clientcommands-startup.txt");
    }

    public static List<String> commands() {
        if (commands == null) {
            commands = new ArrayList<>();
            if (file().exists()) {
                try {
                    commands.addAll(Files.readAllLines(file().toPath(), StandardCharsets.UTF_8));
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
        return commands;
    }

    public static void save() {
        try {
            file().getParentFile().mkdirs();
            Files.write(file().toPath(), commands(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Chat.error("Could not save, see latest.log");
            e.printStackTrace();
        }
    }

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.world == null) {
            ticks = 0;
        } else if (ticks <= 40 && ++ticks == 40) {
            for (String command : new ArrayList<>(commands())) {
                mc.player.sendChatMessage(command);
            }
        }
    }
}
