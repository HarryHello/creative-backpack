package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.BackpackServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ItemEntity.class)
abstract class ItemEntityPickupMixin {
    // Reached only after the loader/vanilla already accepted the real pickup.
    @Redirect(method = "playerTouch", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean creativeBackpack$storePickup(Inventory inventory, ItemStack stack) {
        if (inventory.player instanceof ServerPlayer player && BackpackServer.tryAutoPickup(player, stack)) return true;
        return inventory.add(stack);
    }
}
