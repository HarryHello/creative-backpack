package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.BackpackMenuOverflow;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(AbstractContainerMenu.class)
abstract class BackpackMenuOverflowMixin {
    @Redirect(method = {"removed", "clearContainer"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Inventory;placeItemBackInInventory(Lnet/minecraft/world/item/ItemStack;)V"), require = 2)
    private void creativeBackpack$trackMenuReturn(Inventory inventory, ItemStack stack) {
        BackpackMenuOverflow.returnStack((AbstractContainerMenu) (Object) this, inventory, stack);
    }
}
