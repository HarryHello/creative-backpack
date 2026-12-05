package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractContainerScreen.class)
abstract class BackpackSidebarDragMixin {
    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true, require = 1)
    private void creativeBackpack$drag(double x, double y, int button, double dx, double dy,
                                        CallbackInfoReturnable<Boolean> cir) {
        if (BackpackPanel.drag((Screen) (Object) this, x, y, button, dx, dy)) cir.setReturnValue(true);
    }
}
