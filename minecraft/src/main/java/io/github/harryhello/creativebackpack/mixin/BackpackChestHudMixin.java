package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class BackpackChestHudMixin {
    @Inject(method = "renderHotbarAndDecorations", at = @At("HEAD"), cancellable = true, require = 1)
    private void creativeBackpack$singleHotbar(GuiGraphics gui, DeltaTracker tick, CallbackInfo ci) {
        if (BackpackPanel.combinedChest(Minecraft.getInstance().screen)) ci.cancel();
    }
}
