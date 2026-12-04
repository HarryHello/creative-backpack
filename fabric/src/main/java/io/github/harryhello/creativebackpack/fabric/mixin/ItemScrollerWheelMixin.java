package io.github.harryhello.creativebackpack.fabric.mixin;

import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "fi.dy.masa.itemscroller.event.InputHandler", remap = false)
abstract class ItemScrollerWheelMixin {
    private static final String CONFIG = "fi.dy.masa.itemscroller.config.";
    private static final String HOTKEYS = CONFIG + "Hotkeys";

    @Inject(method = "onMouseScroll(IID)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void creativeBackpack$scrollInventory(int rawX, int rawY, double amount, CallbackInfoReturnable<Boolean> cir) {
        var game = Minecraft.getInstance();
        var screen = game.screen;
        if (screen == null || amount == 0 || !BackpackPanel.hasScrollView(screen)) return;
        try {
            boolean matching = held("MODIFIER_MOVE_MATCHING");
            boolean oneStack = held("MODIFIER_MOVE_STACK");
            if (!value(CONFIG + "Configs$Generic", "MOD_MAIN_TOGGLE")
                || (!matching && !oneStack)
                || (matching && !value(CONFIG + "Configs$Toggles", "SCROLL_MATCHING"))
                || (oneStack && !value(CONFIG + "Configs$Toggles", "SCROLL_STACKS"))
                || held("MODIFIER_MOVE_EVERYTHING")
                || (boolean) Class.forName("fi.dy.masa.itemscroller.util.InputUtils")
                    .getMethod("isRecipeViewOpen").invoke(null)) return;
            var blacklist = Class.forName(CONFIG + "Configs").getField("GUI_BLACKLIST").get(null);
            if (blacklist instanceof java.util.Collection<?> names && names.contains(screen.getClass().getName())) return;
            boolean out = (amount > 0) != value(CONFIG + "Configs$Generic", "REVERSE_SCROLL_DIRECTION_STACKS");
            double x = game.mouseHandler.xpos() * screen.width / game.getWindow().getScreenWidth();
            double y = game.mouseHandler.ypos() * screen.height / game.getWindow().getScreenHeight();
            if (BackpackPanel.scrollStacks(screen, x, y, out, matching)) cir.setReturnValue(true);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Unknown Item Scroller builds keep their normal input handling.
        }
    }

    private static boolean held(String field) throws ReflectiveOperationException {
        Object option = Class.forName(HOTKEYS).getField(field).get(null);
        Object key = option.getClass().getMethod("getKeybind").invoke(option);
        return (boolean) key.getClass().getMethod("isKeybindHeld").invoke(key);
    }

    private static boolean value(String owner, String field) throws ReflectiveOperationException {
        Object option = Class.forName(owner).getField(field).get(null);
        return (boolean) option.getClass().getMethod("getBooleanValue").invoke(option);
    }
}
