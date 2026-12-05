package io.github.harryhello.creativebackpack.fabric.mixin;

import io.github.harryhello.creativebackpack.fabric.FabricBackpackFetch;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "fi.dy.masa.tweakeroo.util.InventoryUtils", remap = false)
abstract class TweakerooRestockMixin {
    // Published 0.21.61 tests the vanilla replacement slot in local 4 after both branches.
    // Observe the miss without altering Tweakeroo's lookup, return path, or inventory behavior.
    @ModifyVariable(method = "restockNewStackToHand", at = @At(value = "LOAD", ordinal = 0), index = 4,
        require = 0, expect = 1, allow = 1, remap = false)
    private static int creativeBackpack$afterVanillaMiss(int replacement, Player player,
            InteractionHand hand, ItemStack reference, boolean allowHotbar) {
        if (replacement == -1 && player == Minecraft.getInstance().player
                && player.containerMenu == player.inventoryMenu
                && player.inventoryMenu.getCarried().isEmpty()
                && player.getItemInHand(hand).isEmpty()
                && !reference.isEmpty() && !reference.isDamageableItem()
                && reference.getMaxStackSize() > 1) {
            FabricBackpackFetch.requestRestock(reference, hand);
        }
        return replacement;
    }
}
