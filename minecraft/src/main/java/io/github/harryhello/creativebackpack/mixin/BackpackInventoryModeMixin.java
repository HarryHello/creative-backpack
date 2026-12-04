package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.BackpackScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(InventoryScreen.class)
abstract class BackpackInventoryModeMixin {
    /** The standalone backpack uses the real inventory menu even in Creative. Never replace the vanilla E screen. */
    @Redirect(method = {"init", "containerTick"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;hasInfiniteItems()Z"), require = 2)
    private boolean creativeBackpack$vanillaCreativeRedirect(MultiPlayerGameMode mode) {
        return !((Object) this instanceof BackpackScreen) && mode.hasInfiniteItems();
    }
}
