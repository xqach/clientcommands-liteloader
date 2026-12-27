package net.earthcomputer.clientcommands;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.play.client.CPacketPlayerDigging;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IWorldEventListener;
import net.minecraft.world.World;

/** After instantly mining a block, asks the server to send that block again. */
public final class GhostBlockFix {
    private static final List<BlockPos> BROKEN = new ArrayList<>();
    private static World watched;

    public static void tick(Minecraft mc) {
        if (mc.world != watched) {
            watched = mc.world;
            BROKEN.clear();
            if (watched != null) {
                watched.addEventListener(listener());
            }
        }
        if (watched == null) {
            return;
        }
        for (BlockPos pos : BROKEN) {
            mc.player.connection.sendPacket(new CPacketPlayerDigging(
                    CPacketPlayerDigging.Action.ABORT_DESTROY_BLOCK, pos, EnumFacing.DOWN));
        }
        BROKEN.clear();
    }

    /**
     * Only one method of the listener matters, the block break effect. A proxy picks it by its
     * parameter types, which works whatever the methods are called in the obfuscated game.
     */
    private static IWorldEventListener listener() {
        Class<?>[] playEvent = { EntityPlayer.class, int.class, BlockPos.class, int.class };
        return (IWorldEventListener) Proxy.newProxyInstance(IWorldEventListener.class.getClassLoader(),
                new Class<?>[] { IWorldEventListener.class }, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        if (method.getName().equals("equals")) {
                            return proxy == args[0];
                        }
                        return method.getName().equals("hashCode") ? System.identityHashCode(proxy) : "GhostBlockFix";
                    }
                    // 2001 is the effect of a block breaking
                    if (Arrays.equals(method.getParameterTypes(), playEvent) && (Integer) args[1] == 2001) {
                        onBlockBroken((BlockPos) args[2], (Integer) args[3]);
                    }
                    return null;
                });
    }

    private static void onBlockBroken(BlockPos pos, int stateId) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!TempRules.get("ghostBlockFix") || mc.player == null || mc.player.isCreative()
                || !mc.gameSettings.keyBindAttack.isKeyDown() || mc.player.getDistanceSqToCenter(pos) > 36) {
            return;
        }
        IBlockState state = Block.getStateById(stateId);
        if (state.getMaterial() != Material.AIR
                && state.getPlayerRelativeBlockHardness(mc.player, mc.world, pos) >= 1) {
            BROKEN.add(pos.toImmutable());
        }
    }
}
