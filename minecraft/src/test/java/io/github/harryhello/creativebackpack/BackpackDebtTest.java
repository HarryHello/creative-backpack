package io.github.harryhello.creativebackpack;

import io.github.harryhello.creativebackpack.api.BackpackDebt;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackDebtTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        verify();
    }

    static void verify() {
        var stack = new ItemStack(Items.IRON_INGOT, 16);
        var key = new StackKey(stack);
        check(!BackpackDebtPolicy.blocks(null, key) && !BackpackDebtPolicy.applyPickup(null, stack)
            && stack.getCount() == 16, "absent provider is no-op");
        var balances = new HashMap<Item, BigInteger>();
        balances.put(Items.IRON_INGOT, BigInteger.TEN);
        balances.put(Items.GOLD_INGOT, BigInteger.TEN.pow(40));
        BackpackDebt.register(new BackpackDebt() {
            public Map<Item, BigInteger> balances(ServerPlayer player) { return balances; }

            public int repayFromPickup(ServerPlayer player, Item item, int offered) {
                balances.computeIfPresent(item, (ignored, count) -> count.subtract(BigInteger.valueOf(offered)));
                return offered;
            }
        });
        check(BackpackDebtPolicy.blocks(null, key), "backpack withdrawal blocked while in debt");
        check(BackpackDebtPolicy.applyPickup(null, stack) && stack.getCount() == 6, "only debt is consumed");
        check(!BackpackDebtPolicy.blocks(null, key) && !BackpackDebtPolicy.applyPickup(null, stack), "cleared balance unlocks");
        var gold = new ItemStack(Items.GOLD_INGOT, 32);
        check(BackpackDebtPolicy.applyPickup(null, gold) && gold.isEmpty()
            && balances.get(Items.GOLD_INGOT).equals(BigInteger.TEN.pow(40).subtract(BigInteger.valueOf(32))),
            "whole stack repays huge debt exactly");
        for (int action : new int[] { PICK_UP, FILL_SLOT, SCROLL_TRANSFER, SCROLL_MATCHING })
            check(withdraws(new Action(action, 1, 0, false, stack)), "extract gesture " + action);
        for (int action : new int[] { DEPOSIT_HOTBAR, DEPOSIT_CURSOR, STASH_SLOT, SCROLL_TRANSFER, SCROLL_MATCHING })
            check(!withdraws(new Action(action, 1, 0, true, stack)), "deposit gesture " + action);
        System.out.println("BackpackDebt: optional provider, pickup remainder, full pickup, unlocking and transfer direction passed");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
