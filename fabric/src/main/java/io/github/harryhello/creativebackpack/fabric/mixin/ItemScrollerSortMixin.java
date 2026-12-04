package io.github.harryhello.creativebackpack.fabric.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The upstream sort callback is already bound to Item Scroller's configured key. */
@Pseudo
@Mixin(targets = "fi.dy.masa.itemscroller.util.InventoryUtils", remap = false)
abstract class ItemScrollerSortMixin {
    @Inject(method = "sortInventory", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void creativeBackpack$sortVirtualPage(CallbackInfo ci) {
        var game = Minecraft.getInstance();
        var screen = game.screen;
        if (screen == null) return;
        var window = game.getWindow();
        double x = game.mouseHandler.xpos() * screen.width / window.getScreenWidth();
        double y = game.mouseHandler.ypos() * screen.height / window.getScreenHeight();
        if (BackpackPanel.sortIndependent(screen, x, y)) ci.cancel();
    }
}
