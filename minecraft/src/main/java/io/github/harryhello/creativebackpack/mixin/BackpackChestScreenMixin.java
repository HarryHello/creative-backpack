package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ContainerScreen.class, ShulkerBoxScreen.class, HopperScreen.class, DispenserScreen.class})
abstract class BackpackChestScreenMixin {
    @Inject(method = "renderBg", at = @At("HEAD"), cancellable = true, require = 1)
    private void creativeBackpack$chestBackground(GuiGraphics gui, float tick, int mx, int my, CallbackInfo ci) {
        if (BackpackPanel.renderChestBackground((AbstractContainerScreen<?>) (Object) this, gui, tick, mx, my)) ci.cancel();
    }
}
