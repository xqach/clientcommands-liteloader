package net.earthcomputer.clientcommands.command;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.client.Minecraft;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;

public class ReplyCommand extends ClientCommand {
    /** Vanilla in English, and two formats that server plugins often use. */
    private static final Pattern[] WHISPERS = {
            Pattern.compile("^(\\w{1,16}) whispers(?: to you)?: "),
            Pattern.compile("^\\[(\\w{1,16}) -> (?:me|you)\\]"),
            Pattern.compile("^From (\\w{1,16}): ") };
    private static volatile String lastSender;

    public ReplyCommand() {
        super("creply", "/creply <message>");
    }

    public static void onChat(ITextComponent message) {
        if (message instanceof TextComponentTranslation) {
            TextComponentTranslation translation = (TextComponentTranslation) message;
            if (translation.getKey().equals("commands.message.display.incoming")) {
                Object name = translation.getFormatArgs()[0];
                lastSender = name instanceof ITextComponent ? ((ITextComponent) name).getUnformattedText()
                        : name.toString();
                return;
            }
        }
        for (Pattern pattern : WHISPERS) {
            Matcher matcher = pattern.matcher(message.getUnformattedText());
            if (matcher.find()) {
                lastSender = matcher.group(1);
            }
        }
    }

    @Override
    public void run(String[] args) {
        if (args.length == 0) {
            throw wrongUsage();
        }
        if (lastSender == null) {
            throw new CommandError("Nobody has sent you a private message yet");
        }
        Minecraft.getMinecraft().player.sendChatMessage("/msg " + lastSender + " " + String.join(" ", args));
    }
}
