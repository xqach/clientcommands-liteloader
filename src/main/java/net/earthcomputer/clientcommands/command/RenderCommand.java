package net.earthcomputer.clientcommands.command;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.earthcomputer.clientcommands.Chat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.util.ResourceLocation;

/** Hides entity types by swapping their renderer for one that draws nothing. */
public class RenderCommand extends ClientCommand {
    private static final Map<Class<? extends Entity>, Render<? extends Entity>> ORIGINALS = new HashMap<>();

    public RenderCommand() {
        super("crender", "/crender <enable|disable> entities [type...]");
    }

    private static final class Hidden extends Render<Entity> {
        Hidden(RenderManager manager) {
            super(manager);
        }

        @Override
        public boolean shouldRender(Entity entity, ICamera camera, double x, double y, double z) {
            return false;
        }

        @Override
        public void doRender(Entity entity, double x, double y, double z, float yaw, float partialTicks) {
        }

        @Override
        public void doRenderShadowAndFire(Entity entity, double x, double y, double z, float yaw, float ticks) {
        }

        @Override
        protected ResourceLocation getEntityTexture(Entity entity) {
            return null;
        }
    }

    /**
     * The renderer map is private and has a different name in the obfuscated game, so it is
     * found by what it holds: the only map in RenderManager with entity classes as keys.
     */
    @SuppressWarnings("unchecked")
    private static Map<Class<? extends Entity>, Render<? extends Entity>> renderers(RenderManager manager) {
        for (Field field : RenderManager.class.getDeclaredFields()) {
            if (!Map.class.isAssignableFrom(field.getType())) {
                continue;
            }
            try {
                field.setAccessible(true);
                Map<?, ?> map = (Map<?, ?>) field.get(manager);
                if (map != null && map.containsKey(EntityPig.class)) {
                    return (Map<Class<? extends Entity>, Render<? extends Entity>>) map;
                }
            } catch (IllegalAccessException e) {
                e.printStackTrace();
            }
        }
        throw new CommandError("Could not find the renderer list");
    }

    @Override
    public void run(String[] args) {
        if (args.length < 2 || !args[1].equals("entities")
                || !(args[0].equals("enable") || args[0].equals("disable"))) {
            throw wrongUsage();
        }
        boolean enable = args[0].equals("enable");
        List<ResourceLocation> types = new ArrayList<>();
        if (args.length == 2) {
            types.addAll(EntityList.getEntityNameList());
        }
        for (int i = 2; i < args.length; i++) {
            ResourceLocation type = new ResourceLocation(args[i]);
            if (EntityList.REGISTRY.getObject(type) == null) {
                throw new CommandError("Unknown or unsupported entity " + args[i]);
            }
            types.add(type);
        }
        RenderManager manager = Minecraft.getMinecraft().getRenderManager();
        Map<Class<? extends Entity>, Render<? extends Entity>> renderers = renderers(manager);
        int count = 0;
        for (ResourceLocation type : types) {
            Class<? extends Entity> kind = EntityList.REGISTRY.getObject(type);
            if (kind == null) {
                continue;
            }
            if (enable && ORIGINALS.containsKey(kind)) {
                renderers.put(kind, ORIGINALS.remove(kind));
                count++;
            } else if (!enable && !ORIGINALS.containsKey(kind)) {
                Render<? extends Entity> original = manager.getEntityClassRenderObject(kind);
                if (original != null) {
                    ORIGINALS.put(kind, original);
                    renderers.put(kind, new Hidden(manager));
                    count++;
                }
            }
        }
        Chat.print((enable ? "Enabled" : "Disabled") + " rendering of " + count + " entity types");
    }

    @Override
    public List<String> complete(String[] args) {
        if (args.length == 1) {
            return Arrays.asList("enable", "disable");
        }
        if (args.length == 2) {
            return Arrays.asList("entities");
        }
        List<String> names = new ArrayList<>();
        for (ResourceLocation name : EntityList.getEntityNameList()) {
            names.add(name.toString().replace("minecraft:", ""));
        }
        return names;
    }
}
