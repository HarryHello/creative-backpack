package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.BackpackMenuOverflow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Inventory.class)
abstract class BackpackInventoryOverflowMixin {
    @Redirect(method = "placeItemBackInInventory(Lnet/minecraft/world/item/ItemStack;Z)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Player;drop(Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/item/ItemEntity;"), require = 1)
    private ItemEntity creativeBackpack$saveOverflow(Player player, ItemStack stack, boolean random) {
        if (BackpackMenuOverflow.storeInsteadOfDropping(player, stack)) return null;
        return player.drop(stack, random);
    }
}
