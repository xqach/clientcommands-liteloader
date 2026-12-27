package net.earthcomputer.clientcommands.command;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import io.netty.buffer.Unpooled;
import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CPacketCustomPayload;

public class BookCommand extends ClientCommand {
    public BookCommand() {
        super("cbook", "/cbook <fill|random|ascii> [pages 1-50] [seed]");
    }

    @Override
    public void run(String[] args) {
        if (args.length == 0) {
            throw wrongUsage();
        }
        int pageCount;
        Random rand;
        try {
            pageCount = args.length > 1 ? Integer.parseInt(args[1]) : 50;
            rand = args.length > 2 ? new Random(Long.parseLong(args[2])) : new Random();
        } catch (NumberFormatException e) {
            throw wrongUsage();
        }
        if (pageCount < 1 || pageCount > 50 || !Arrays.asList("fill", "random", "ascii").contains(args[0])) {
            throw wrongUsage();
        }
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        ItemStack book = player.getHeldItemMainhand();
        if (book.getItem() != Items.WRITABLE_BOOK) {
            throw new CommandError("Hold a book and quill in your main hand");
        }
        NBTTagList pages = new NBTTagList();
        for (int page = 0; page < pageCount; page++) {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 210; i++) {
                if (args[0].equals("fill")) {
                    text.append('\uffff');
                } else if (args[0].equals("ascii")) {
                    text.append((char) (0x20 + rand.nextInt(0x5f)));
                } else {
                    // any character from 0x80 up, skipping the surrogate range
                    int c = 0x80 + rand.nextInt(0x10000 - 0x800 - 0x80);
                    text.append((char) (c < 0xd800 ? c : c + 0x800));
                }
            }
            pages.appendTag(new NBTTagString(text.toString()));
        }
        book.setTagInfo("pages", pages);
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        buffer.writeItemStack(book);
        player.connection.sendPacket(new CPacketCustomPayload("MC|BEdit", buffer));
        Chat.print("Filled the book");
    }

    @Override
    public List<String> complete(String[] args) {
        return args.length == 1 ? Arrays.asList("fill", "random", "ascii") : super.complete(args);
    }
}
