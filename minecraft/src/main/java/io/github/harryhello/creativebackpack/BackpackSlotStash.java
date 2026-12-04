package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

final class BackpackSlotStash {
    private BackpackSlotStash() {}

    /** The caller must resolve and authorize the live destination before moving anything. */
    static StackKey move(ServerPlayer player, AbstractContainerMenu menu, BackpackPackets.Action action,
                         BackpackStorage destination) {
        if (player.containerMenu != menu || menu.containerId != action.menuId() || action.slot() < 0
            || action.slot() >= menu.slots.size() || action.stack().isEmpty() || !menu.getCarried().isEmpty()) return null;
        var slot = menu.getSlot(action.slot());
        var source = slot.getItem();
        if (source.isEmpty() || source.getCount() != action.stack().getCount()
            || !ItemStack.isSameItemSameComponents(source, action.stack())
            || !ContainerAccess.canStash(player, menu, slot)) return null;
        var key = new StackKey(source);
        var ledger = destination.ledger(key);
        var moved = slot.safeTake(source.getCount(), source.getCount(), player);
        if (moved.isEmpty()) return null;
        ledger.deposit(new StackKey(moved), BigInteger.valueOf(moved.getCount()));
        menu.broadcastChanges();
        return key;
    }
}
