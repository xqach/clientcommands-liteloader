package net.earthcomputer.clientcommands;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

import net.minecraft.client.Minecraft;

/** Aliases are saved in config/clientcommands-aliases.properties. */
public final class Aliases {
    private static Map<String, String> aliases;

    private static File file() {
        return new File(Minecraft.getMinecraft().mcDataDir, "config/clientcommands-aliases.properties");
    }

    public static Map<String, String> all() {
        if (aliases == null) {
            aliases = new TreeMap<>();
            Properties saved = new Properties();
            if (file().exists()) {
                try (InputStream in = new FileInputStream(file())) {
                    saved.load(in);
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
            for (String name : saved.stringPropertyNames()) {
                aliases.put(name, saved.getProperty(name));
            }
        }
        return aliases;
    }

    public static void save() {
        Properties saved = new Properties();
        saved.putAll(all());
        file().getParentFile().mkdirs();
        try (OutputStream out = new FileOutputStream(file())) {
            saved.store(out, "Client command aliases");
        } catch (IOException e) {
            Chat.error("Could not save aliases, see latest.log");
            e.printStackTrace();
        }
    }
}
