package net.earthcomputer.clientcommands.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

public class FindCommand extends ClientCommand {
    public FindCommand() {
        super("cfind", "/cfind <type> [rmin|rmax|order|limit|name <value>]...");
    }

    @Override
    public void run(String[] args) {
        if (args.length % 2 == 0) {
            throw wrongUsage();
        }
        ResourceLocation type = new ResourceLocation(args[0]);
        Class<? extends Entity> kind = type.equals(new ResourceLocation("player")) ? EntityPlayer.class
                : EntityList.REGISTRY.getObject(type);
        if (kind == null) {
            throw new CommandError("Unknown entity type " + args[0]);
        }
        Entity player = Minecraft.getMinecraft().player;
        Stream<Entity> found = Minecraft.getMinecraft().world.loadedEntityList.stream()
                .filter(e -> e != player && kind.isInstance(e));
        Comparator<Entity> nearest = Comparator.comparingDouble(e -> player.getDistanceSq(e));
        try {
            for (int i = 1; i < args.length; i += 2) {
                String value = args[i + 1];
                switch (args[i]) {
                case "rmin":
                    double min = Double.parseDouble(value);
                    found = found.filter(e -> player.getDistanceSq(e) >= min * min);
                    break;
                case "rmax":
                    double max = Double.parseDouble(value);
                    found = found.filter(e -> player.getDistanceSq(e) <= max * max);
                    break;
                case "order":
                    if (value.equals("nearest")) {
                        found = found.sorted(nearest);
                    } else if (value.equals("furthest")) {
                        found = found.sorted(nearest.reversed());
                    } else if (value.equals("random")) {
                        List<Entity> mixed = found.collect(Collectors.toList());
                        Collections.shuffle(mixed);
                        found = mixed.stream();
                    } else {
                        throw wrongUsage();
                    }
                    break;
                case "limit":
                    found = found.limit(Integer.parseInt(value));
                    break;
                case "name":
                    found = found.filter(e -> e.getName().equalsIgnoreCase(value));
                    break;
                default:
                    throw wrongUsage();
                }
            }
        } catch (IllegalArgumentException e) {
            throw wrongUsage();
        }
        List<Entity> list = found.collect(Collectors.toList());
        Chat.print(list.size() + " entities matched");
        for (Entity e : list) {
            Chat.printPos(e.getName() + " at ", new BlockPos(e),
                    String.format(", %.1f blocks away", player.getDistance(e)));
        }
    }

    @Override
    public List<String> complete(String[] args) {
        if (args.length == 1) {
            List<String> types = new ArrayList<>();
            types.add("player");
            for (ResourceLocation name : EntityList.getEntityNameList()) {
                types.add(name.toString().replace("minecraft:", ""));
            }
            return types;
        }
        if (args.length % 2 == 0) {
            return Arrays.asList("rmin", "rmax", "order", "limit", "name");
        }
        if (args[args.length - 2].equals("order")) {
            return Arrays.asList("nearest", "furthest", "random");
        }
        return Collections.emptyList();
    }
}
