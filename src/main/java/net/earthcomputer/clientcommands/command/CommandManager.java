package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.earthcomputer.clientcommands.Aliases;
import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;

public final class CommandManager {
    private static final Map<String, ClientCommand> COMMANDS = new TreeMap<>();

    static {
        register(new CalcCommand());
        register(new HelpCommand());
        register(new AbortCommand());
        register(new TempRuleCommand());
        register(new EnchantCommand());
        register(new CrackRngCommand());
        register(new FishCommand());
        register(new StartupCommand());
        register(new SignSearchCommand());
        register(new ReplyCommand());
        register(new PosCommand());
        register(new ShrugCommand());
        register(new GetDataCommand());
        register(new PingCommand());
        register(new RenderCommand());
        register(new TimeCommand());
        register(new WeatherCommand());
        register(new BookCommand());
        register(new LookCommand());
        register(new NoteCommand());
        register(new RelogCommand());
        register(new CalcStackCommand());
        register(new AliasCommand());
        register(new FindCommand());
        register(new FindBlockCommand());
        register(new FindItemCommand());
    }

    private static void register(ClientCommand command) {
        COMMANDS.put(command.name, command);
    }

    static Map<String, ClientCommand> commands() {
        return COMMANDS;
    }

    /** Returns true if the message was a client command and must not reach the server. */
    public static boolean execute(String message) {
        if (!message.startsWith("/")) {
            return false;
        }
        String[] parts = message.substring(1).trim().split(" +");
        ClientCommand command = COMMANDS.get(parts[0]);
        if (command == null && Aliases.all().containsKey(parts[0])) {
            runAlias(message);
            return true;
        }
        if (command == null) {
            return false;
        }
        try {
            command.run(Arrays.copyOfRange(parts, 1, parts.length));
        } catch (CommandError e) {
            Chat.error(e.getMessage());
        } catch (RuntimeException e) {
            e.printStackTrace();
            Chat.error("The command failed, see latest.log");
        }
        return true;
    }

    private static void runAlias(String message) {
        String expanded = message;
        for (int depth = 0; depth < 10; depth++) {
            String[] parts = expanded.substring(1).split(" ", 2);
            String target = Aliases.all().get(parts[0]);
            if (target == null) {
                if (!execute(expanded)) {
                    Minecraft.getMinecraft().player.sendChatMessage(expanded);
                }
                return;
            }
            expanded = parts.length > 1 ? target + " " + parts[1] : target;
            if (!expanded.startsWith("/")) {
                Minecraft.getMinecraft().player.sendChatMessage(expanded);
                return;
            }
        }
        Chat.error("That alias refers to itself");
    }

    /** Tab completions for the text left of the cursor. */
    public static List<String> complete(String text) {
        List<String> result = new ArrayList<>();
        if (!text.startsWith("/")) {
            return result;
        }
        String[] parts = text.substring(1).split(" ", -1);
        if (parts.length == 1) {
            for (String name : COMMANDS.keySet()) {
                if (name.startsWith(parts[0])) {
                    result.add("/" + name);
                }
            }
            for (String name : Aliases.all().keySet()) {
                if (name.startsWith(parts[0])) {
                    result.add("/" + name);
                }
            }
        } else if (COMMANDS.containsKey(parts[0])) {
            String last = parts[parts.length - 1];
            for (String option : COMMANDS.get(parts[0]).complete(Arrays.copyOfRange(parts, 1, parts.length))) {
                if (option.startsWith(last)) {
                    result.add(option);
                }
            }
        }
        return result;
    }
}
