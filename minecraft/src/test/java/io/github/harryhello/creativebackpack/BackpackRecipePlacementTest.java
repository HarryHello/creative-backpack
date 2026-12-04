package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import io.github.harryhello.creativebackpack.api.BackpackId;
import io.github.harryhello.creativebackpack.core.BackpackInventory;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class BackpackRecipePlacementTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        run();
        System.out.println("BackpackRecipePlacement: repeated clicks, mixed stacks, exact budget, full cap, and overflow origin passed");
    }

    static void run() {
        var grid = new SimpleContainer(3);
        var first = new Slot(grid, 0, 0, 0);
        var second = new Slot(grid, 1, 0, 0);
        var third = new Slot(grid, 2, 0, 0);
        var oak = new StackKey(new ItemStack(Items.OAK_PLANKS));
        var birch = new StackKey(new ItemStack(Items.BIRCH_PLANKS));
        var bag = new BackpackInventory<StackKey>();
        bag.deposit(oak, BigInteger.valueOf(7));
        first.set(oak.stack(1));
        second.set(oak.stack(1));
        var pair = List.of(first, second);
        check(BackpackRecipes.repeatAmount(pair, Map.of(), bag, false, 2, 64) == 2,
            "a second click reaches both occupied recipe slots");
        first.set(oak.stack(2));
        second.set(oak.stack(2));
        check(BackpackRecipes.repeatAmount(pair, Map.of(), bag, false, 3, 64) == 3,
            "a third click still sees the backpack");
        check(BackpackRecipes.repeatAmount(pair, Map.of(oak, 1), bag, true, 3, 64) == 6,
            "shift top-up combines inventory and backpack for a complete batch");
        check(bag.count(oak).equals(BigInteger.valueOf(7)), "planning never debits the bag");

        first.set(oak.stack(4));
        second.set(oak.stack(1));
        third.set(birch.stack(1));
        var uneven = List.of(first, second, third);
        check(BackpackRecipes.repeatAmount(uneven, Map.of(), bag, false, 2, 64) == 0,
            "no debit when a distinct ingredient is missing");
        check(BackpackRecipes.repeatAmount(uneven, Map.of(birch, 6), bag, true, 2, 64) == 6,
            "don't debit for the units already in each uneven slot");
        bag.deposit(oak, BigInteger.valueOf(1000));
        check(BackpackRecipes.repeatAmount(pair, Map.of(), bag, true, 2, 16) == 16, "respect the slot cap");

        var shared = BackpackId.shared(UUID.randomUUID());
        var other = BackpackId.shared(UUID.randomUUID());
        var original = oak.stack(4);
        BackpackMenuOverflow.rememberSharedOrigin(null, original, shared, ignored -> true, 3);
        check(BackpackMenuOverflow.takeOrigin(original.copy()) == null, "same-value personal items aren't marked as shared");
        original.shrink(2);
        var replacement = oak.stack(5);
        BackpackMenuOverflow.keepOrigin(original, replacement);
        BackpackMenuOverflow.rememberSharedOrigin(null, replacement, shared, ignored -> true, 1);
        var exact = BackpackMenuOverflow.takeOrigin(replacement);
        check(exact != null && shared.equals(exact.source()) && exact.count() == 3,
            "existing shared attribution follows a top-up and is capped at units actually present");

        BackpackMenuOverflow.rememberSharedOrigin(null, replacement, shared, ignored -> true, 1);
        BackpackMenuOverflow.rememberSharedOrigin(null, replacement, other, ignored -> true, 1);
        var ambiguous = BackpackMenuOverflow.takeOrigin(replacement);
        check(ambiguous != null && ambiguous.source() == null && ambiguous.count() == 0,
            "merged sources never give authorization to auto-deposit into either shared bag");
    }

    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }
}
