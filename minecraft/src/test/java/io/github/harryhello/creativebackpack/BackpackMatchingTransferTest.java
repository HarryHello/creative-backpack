package io.github.harryhello.creativebackpack;

import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class BackpackMatchingTransferTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        verify();
    }

    static void verify() {
        var inventory = new SimpleContainer(5);
        var stone = new ItemStack(Items.STONE);
        var tagged = stone.copyWithCount(8);
        tagged.set(DataComponents.CUSTOM_NAME, Component.literal("Keep"));
        inventory.setItem(1, stone.copyWithCount(60));
        inventory.setItem(2, tagged);
        inventory.setItem(3, new ItemStack(Items.DIRT, 20));
        var key = new StackKey(stone);
        var slots = List.of(
            new Slot(inventory, 0, 0, 0) {
                @Override public int getMaxStackSize() { return 16; }
            },
            new Slot(inventory, 1, 0, 0),
            new Slot(inventory, 2, 0, 0),
            new Slot(inventory, 3, 0, 0),
            new Slot(inventory, 4, 0, 0) {
                @Override public boolean mayPlace(ItemStack ignored) { return false; }
            });
        check(!BackpackMatchingTransfer.matches(key, tagged), "component variants must not match");
        check(BackpackMatchingTransfer.matches(key, inventory.getItem(1)), "count is not part of the key");
        check(BackpackMatchingTransfer.capacity(slots, key) == 20, "capacity honors filters and slot caps");
        check(BackpackMatchingTransfer.insert(slots, key, 6) == 6, "insert exact quantity");
        check(inventory.getItem(1).getCount() == 64 && inventory.getItem(0).getCount() == 2, "top up existing stacks first");
        check(BackpackMatchingTransfer.insert(slots, key, 10_000) == 14, "oversized requests stop at capacity");
        check(inventory.getItem(2).getCount() == 8 && ItemStack.isSameItemSameComponents(inventory.getItem(2), tagged)
            && inventory.getItem(3).is(Items.DIRT) && inventory.getItem(4).isEmpty(), "unrelated stacks and forbidden slot unchanged");
        check(BackpackMatchingTransfer.removeMatching(slots, key) == 80, "deposit removes every exact matching stack");
        check(inventory.getItem(0).isEmpty() && inventory.getItem(1).isEmpty()
            && inventory.getItem(2).getCount() == 8 && inventory.getItem(3).getCount() == 20,
            "deposit preserves nonmatching component variants and different items");
        System.out.println("BackpackMatchingTransfer: nine checks passed");
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
