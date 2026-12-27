package net.earthcomputer.clientcommands.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.earthcomputer.clientcommands.fishing.FishingCracker;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemFishingRod;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.world.World;

/**
 * Tracks client-side fishing rod throws and retractions for {@link FishingCracker}.
 *
 * Method descriptors are written out (remap = false) for Notch (vanilla), SRG (Forge), and MCP (dev).
 */
@Mixin(ItemFishingRod.class)
public abstract class MixinItemFishingRod {

    @Inject(method = {
            "a(Lamu;Laed;Lub;)Lue;",
            "func_77659_a(Lnet/minecraft/world/World;Lnet/minecraft/entity/player/EntityPlayer;Lnet/minecraft/util/EnumHand;)Lnet/minecraft/util/ActionResult;",
            "onItemRightClick(Lnet/minecraft/world/World;Lnet/minecraft/entity/player/EntityPlayer;Lnet/minecraft/util/EnumHand;)Lnet/minecraft/util/ActionResult;"
    }, at = @At("HEAD"), remap = false)
    private void onFishingRodRightClick(World worldIn, EntityPlayer playerIn, EnumHand handIn,
            CallbackInfoReturnable<ActionResult<ItemStack>> cir) {
        if (worldIn.isRemote && playerIn == Minecraft.getMinecraft().player && FishingCracker.canManipulateFishing()) {
            if (playerIn.fishEntity != null) {
                FishingCracker.onRetractedFishingRod();
            } else {
                FishingCracker.onThrownFishingRod(playerIn.getHeldItem(handIn), handIn);
            }
        }
    }
}
