package io.github.harryhello.creativebackpack;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class BackpackGesturesTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        verify();
    }

    static void verify() {
        var stone = new ItemStack(Items.STONE);
        var dirt = new ItemStack(Items.DIRT);
        check(BackpackGestures.fillCapacity(ItemStack.EMPTY, stone, 99, false), 64, "vanilla item cap");
        check(BackpackGestures.fillCapacity(stone.copyWithCount(30), stone, 32, false), 2, "compatible partial stack");
        check(BackpackGestures.fillCapacity(dirt, stone, 64, false), 0, "incompatible stack");
        check(BackpackGestures.fillCapacity(stone.copyWithCount(64), stone, 64, false), 0, "full stack");
        check(BackpackGestures.fillCapacity(ItemStack.EMPTY, stone, 64, true), 1, "independent identity");
        check(BackpackGestures.fillCapacity(ItemStack.EMPTY, stone, 0, true), 0, "slot limit wins");
        System.out.println("BackpackGestures: six slot capacity checks passed");
    }

    private static void check(int actual, int expected, String description) {
        if (actual != expected) throw new AssertionError(description + ": " + actual + " instead of " + expected);
    }
}
