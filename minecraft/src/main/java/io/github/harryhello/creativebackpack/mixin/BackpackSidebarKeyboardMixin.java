package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class BackpackSidebarKeyboardMixin {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true, require = 1)
    private void creativeBackpack$type(long window, int codePoint, int modifiers, CallbackInfo ci) {
        if (window == minecraft.getWindow().getWindow() && Character.isBmpCodePoint(codePoint)
            && BackpackPanel.type(minecraft.screen, (char)codePoint, modifiers)) ci.cancel();
    }
}
