package net.earthcomputer.clientcommands.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.earthcomputer.clientcommands.fishing.FishingCracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.SPacketEntityMetadata;
import net.minecraft.network.play.server.SPacketSoundEffect;
import net.minecraft.network.play.server.SPacketSpawnExperienceOrb;
import net.minecraft.network.play.server.SPacketSpawnObject;
import net.minecraft.network.play.server.SPacketTimeUpdate;

/**
 * Hooks NetHandlerPlayClient on both the Netty IO thread (HEAD, for sub-millisecond timing)
 * and the main client thread (TAIL, after world/entity state is updated).
 *
 * Method descriptors are written out (remap = false) for Notch (vanilla), SRG (Forge), and MCP (dev).
 */
@Mixin(NetHandlerPlayClient.class)
public abstract class MixinNetHandlerPlayClient {

    /**
     * Vanilla 1.12.2 mutates {@code packet.setData(0)} inside handleSpawnObject for type 90 (EntityFishHook),
     * so we capture the original data value at HEAD on the main thread before passing it to TAIL.
     */
    @Unique
    private int clientcommandsSpawnObjectData;

    @Inject(method = {
            "a(Lhx;)V",
            "func_147235_a(Lnet/minecraft/network/play/server/SPacketSpawnObject;)V",
            "handleSpawnObject(Lnet/minecraft/network/play/server/SPacketSpawnObject;)V"
    }, at = @At("HEAD"), remap = false)
    private void onHandleSpawnObjectHead(SPacketSpawnObject packet, CallbackInfo ci) {
        if (!Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            FishingCracker.onFishingBobberEntityNetwork(packet);
        } else {
            clientcommandsSpawnObjectData = packet.getData();
            if (FishingCracker.state == FishingCracker.State.WAITING_FOR_BOBBER) {
                FishingCracker.onFishingBobberEntityNetwork(packet);
            }
        }
    }

    @Inject(method = {
            "a(Lhx;)V",
            "func_147235_a(Lnet/minecraft/network/play/server/SPacketSpawnObject;)V",
            "handleSpawnObject(Lnet/minecraft/network/play/server/SPacketSpawnObject;)V"
    }, at = @At("TAIL"), remap = false)
    private void onHandleSpawnObjectTail(SPacketSpawnObject packet, CallbackInfo ci) {
        FishingCracker.onSpawnObjectMain(packet, clientcommandsSpawnObjectData);
    }

    @Inject(method = {
            "a(Lkd;)V",
            "func_147284_a(Lnet/minecraft/network/play/server/SPacketEntityMetadata;)V",
            "handleEntityMetadata(Lnet/minecraft/network/play/server/SPacketEntityMetadata;)V"
    }, at = @At("TAIL"), remap = false)
    private void onHandleEntityMetadataTail(SPacketEntityMetadata packet, CallbackInfo ci) {
        FishingCracker.onEntityMetadataMain(packet);
    }

    @Inject(method = {
            "a(Lhy;)V",
            "func_147286_a(Lnet/minecraft/network/play/server/SPacketSpawnExperienceOrb;)V",
            "handleSpawnExperienceOrb(Lnet/minecraft/network/play/server/SPacketSpawnExperienceOrb;)V"
    }, at = @At("TAIL"), remap = false)
    private void onHandleSpawnExperienceOrbTail(SPacketSpawnExperienceOrb packet, CallbackInfo ci) {
        FishingCracker.onExperienceOrbSpawnMain(packet);
    }

    @Inject(method = {
            "a(Lko;)V",
            "func_147285_a(Lnet/minecraft/network/play/server/SPacketTimeUpdate;)V",
            "handleTimeUpdate(Lnet/minecraft/network/play/server/SPacketTimeUpdate;)V"
    }, at = @At("HEAD"), remap = false)
    private void onHandleTimeUpdateHead(SPacketTimeUpdate packet, CallbackInfo ci) {
        if (!Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            FishingCracker.onTimeSyncNetwork(packet);
        }
    }

    @Inject(method = {
            "a(Lkq;)V",
            "func_184327_a(Lnet/minecraft/network/play/server/SPacketSoundEffect;)V",
            "handleSoundEffect(Lnet/minecraft/network/play/server/SPacketSoundEffect;)V"
    }, at = @At("HEAD"), remap = false)
    private void onHandleSoundEffectHead(SPacketSoundEffect packet, CallbackInfo ci) {
        if (!Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            FishingCracker.onSoundEffectNetwork(packet);
        }
    }
}
