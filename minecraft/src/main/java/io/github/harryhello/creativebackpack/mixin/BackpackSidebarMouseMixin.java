package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(MouseHandler.class)
abstract class BackpackSidebarMouseMixin {
    @Redirect(method = "onScroll", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/screens/Screen;mouseScrolled(DDDD)Z"), require = 1)
    private boolean creativeBackpack$scroll(Screen screen, double x, double y, double dx, double dy) {
        return BackpackPanel.scroll(screen, x, y, dx, dy) || screen.mouseScrolled(x, y, dx, dy);
    }
}
