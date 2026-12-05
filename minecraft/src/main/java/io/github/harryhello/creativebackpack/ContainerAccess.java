package io.github.harryhello.creativebackpack;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;

public final class ContainerAccess {
    private ContainerAccess() {}

    // Exact built-in menu families only; subclasses may have custom extraction rules.
    public static boolean supports(AbstractContainerMenu menu) {
        Class<?> type = menu.getClass();
        return type == InventoryMenu.class || type == CraftingMenu.class || type == ChestMenu.class
            || type == ShulkerBoxMenu.class || type == HopperMenu.class || type == DispenserMenu.class
            || type == FurnaceMenu.class || type == BlastFurnaceMenu.class || type == SmokerMenu.class;
    }

    public static boolean canStash(Player player, AbstractContainerMenu menu, Slot slot) {
        if (!supports(menu) || !slot.isActive() || !slot.mayPickup(player)) return false;
        if (slot.container == player.getInventory()) {
            int index = menu.slots.indexOf(slot);
            if (menu instanceof InventoryMenu) return index >= 9 && index < 45;
            return index >= menu.slots.size() - 36;
        }
        if (menu instanceof AbstractFurnaceMenu) return slot.index == 0 || slot.index == 1;
        if (menu instanceof CraftingMenu || menu instanceof InventoryMenu) return false;
        return slot.getClass() == Slot.class;
    }
}
