package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** A matching-scroll operation is bounded by the active vanilla menu, not by bag stock. */
final class BackpackMatchingTransfer {
    private BackpackMatchingTransfer() {}

    static List<Slot> slots(ServerPlayer player, AbstractContainerMenu menu, int source, StackKey key) {
        if (source < -1 || source >= menu.slots.size()) return List.of();
        Container inventory = player.getInventory();
        if (source >= 0) {
            var hovered = menu.getSlot(source);
            if (!ContainerAccess.canStash(player, menu, hovered)
                || !matches(key, hovered.getItem())) return List.of();
            inventory = hovered.container;
        }
        List<Slot> slots = new ArrayList<>();
        for (var slot : menu.slots) {
            if (slot.container == inventory && ContainerAccess.canStash(player, menu, slot)) slots.add(slot);
        }
        return slots;
    }

    static boolean deposit(List<Slot> slots, StackKey key, BackpackStorage bag) {
        if (slots.isEmpty()) return false;
        var ledger = bag.ledger(key);
        int moved = removeMatching(slots, key);
        if (moved == 0) return false;
        ledger.deposit(key, BigInteger.valueOf(moved));
        return true;
    }

    static int removeMatching(List<Slot> slots, StackKey key) {
        int moved = 0;
        for (var slot : slots) {
            var stack = slot.getItem();
            if (!matches(key, stack)) continue;
            var removed = slot.remove(stack.getCount());
            if (removed.isEmpty()) continue;
            moved += removed.getCount();
            slot.setChanged();
        }
        return moved;
    }

    static int capacity(List<Slot> slots, StackKey key) {
        ItemStack sample = key.stack(1);
        int count = 0;
        for (var slot : slots) count += room(slot, sample);
        return count;
    }

    static int insert(List<Slot> slots, StackKey key, int offered) {
        ItemStack sample = key.stack(1);
        int remaining = offered;
        // Top existing stacks up before occupying empty slots.
        for (boolean empty : new boolean[]{false, true}) {
            for (var slot : slots) {
                if (slot.getItem().isEmpty() != empty) continue;
                int moved = Math.min(remaining, room(slot, sample));
                if (moved <= 0) continue;
                if (empty) slot.set(sample.copyWithCount(moved));
                else {
                    slot.getItem().grow(moved);
                    slot.setChanged();
                }
                remaining -= moved;
                if (remaining == 0) return offered;
            }
        }
        return offered - remaining;
    }

    private static int room(Slot slot, ItemStack sample) {
        var stack = slot.getItem();
        if ((!stack.isEmpty() && !ItemStack.isSameItemSameComponents(sample, stack)) || !slot.mayPlace(sample)) return 0;
        return Math.max(0, Math.min(sample.getMaxStackSize(), slot.getMaxStackSize(sample)) - stack.getCount());
    }

    static boolean matches(StackKey key, ItemStack stack) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(key.stack(1), stack);
    }
}
