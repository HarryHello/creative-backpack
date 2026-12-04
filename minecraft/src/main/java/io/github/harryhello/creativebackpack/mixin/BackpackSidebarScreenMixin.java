package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Screen.class)
abstract class BackpackSidebarScreenMixin {
    @Inject(method = "renderWithTooltip", at = @At("HEAD"), require = 1)
    private void creativeBackpack$arrangeSidebar(GuiGraphics gfx, int mx, int my, float tick, CallbackInfo ci) {
        BackpackPanel.prepareWithButton((Screen) (Object) this);
    }
}
