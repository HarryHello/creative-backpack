package io.github.harryhello.creativebackpack.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/** Read-only hover projection for recipe viewers, never a real inventory slot. */
public final class BackpackRecipeFocus {
    private BackpackRecipeFocus() {}
    public record Hit(ItemStack stack, int x, int y, int size) {}

    public static Hit at(Screen screen, double x, double y) {
        return screen instanceof BackpackScreen main ? main.recipeFocus(x, y) : BackpackPanel.recipeFocus(screen, x, y);
    }
}
