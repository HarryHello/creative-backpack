package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
abstract class BackpackChestLabelsMixin {
    @Inject(method = "renderLabels", at = @At("HEAD"), cancellable = true, require = 1)
    private void creativeBackpack$labels(GuiGraphics gui, int mx, int my, CallbackInfo ci) {
        if (BackpackPanel.renderChestLabels((AbstractContainerScreen<?>) (Object) this, gui)) ci.cancel();
    }
}
