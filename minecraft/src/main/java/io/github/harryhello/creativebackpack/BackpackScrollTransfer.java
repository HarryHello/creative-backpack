package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

final class BackpackScrollTransfer {
    private static final WeakHashMap<ServerPlayer, Integer> LAST_TICK = new WeakHashMap<>();

    private BackpackScrollTransfer() {}

    static boolean allowed(ServerPlayer player, AbstractContainerMenu menu, BackpackPackets.Action action) {
        if (menu != player.containerMenu || menu.containerId != action.menuId()
            || !menu.getCarried().isEmpty() || action.stack().isEmpty()) return false;
        int tick = player.serverLevel().getServer().getTickCount();
        Integer previous = LAST_TICK.put(player, tick);
        return previous == null || previous != tick;
    }

    static int limit(StackKey key) {
        return key.individual() ? 1 : key.stack(1).getMaxStackSize();
    }

    static int putInInventory(ServerPlayer player, StackKey key, int offered) {
        if (offered <= 0) return 0;
        var remaining = key.stack(offered);
        player.getInventory().add(remaining);
        return offered - remaining.getCount();
    }

    static boolean deposit(ServerPlayer player, AbstractContainerMenu menu, int source, StackKey key, BackpackStorage bag) {
        if (source == -1) {
            // Only this player's main inventory. Do not implicitly remove armor, offhand or another container.
            var inventory = player.getInventory();
            for (int i = 0; i < 36; i++) {
                var stack = inventory.getItem(i);
                if (stack.isEmpty() || !key.equals(new StackKey(stack))) continue;
                var ledger = bag.ledger(key);
                var removed = inventory.removeItem(i, Math.min(limit(key), stack.getCount()));
                if (removed.isEmpty()) return false;
                ledger.deposit(key, BigInteger.valueOf(removed.getCount()));
                inventory.setChanged();
                return true;
            }
            return false;
        }
        if (source < 0 || source >= menu.slots.size()) return false;
        var slot = menu.getSlot(source);
        var stack = slot.getItem();
        if (stack.isEmpty() || !key.equals(new StackKey(stack)) || !ContainerAccess.canStash(player, menu, slot)) return false;
        var ledger = bag.ledger(key);
        ItemStack removed = slot.remove(Math.min(limit(key), stack.getCount()));
        if (removed.isEmpty()) return false;
        ledger.deposit(key, BigInteger.valueOf(removed.getCount()));
        slot.setChanged();
        return true;
    }
}
