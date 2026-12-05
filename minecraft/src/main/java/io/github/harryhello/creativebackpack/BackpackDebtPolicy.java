package io.github.harryhello.creativebackpack;

import com.mojang.logging.LogUtils;
import io.github.harryhello.creativebackpack.api.BackpackDebt;
import java.math.BigInteger;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

public final class BackpackDebtPolicy {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile BackpackDebt provider;

    private BackpackDebtPolicy() {}

    public static synchronized void register(BackpackDebt addOn) {
        if (provider != null) throw new IllegalStateException("Creative Backpack already has a debt provider");
        provider = Objects.requireNonNull(addOn);
    }

    public static void refresh(ServerPlayer player) {
        if (!player.serverLevel().getServer().isSameThread())
            throw new IllegalStateException("Call on the logical server thread");
        BackpackServer.refreshDebt(player);
    }

    static boolean blocks(ServerPlayer player, StackKey key) { return blocks(player, key.stack(1).getItem()); }

    static boolean blocks(ServerPlayer player, Item item) {
        var addOn = provider;
        if (addOn == null) return false;
        try {
            return addOn.balances(player).getOrDefault(item, BigInteger.ZERO).signum() > 0;
        } catch (RuntimeException e) {
            LOGGER.warn("Creative Backpack debt provider failed; withdrawal denied", e);
            return true;
        }
    }

    static boolean applyPickup(ServerPlayer player, ItemStack stack) {
        var addOn = provider;
        if (addOn == null) return false;
        try {
            var due = addOn.balances(player).getOrDefault(stack.getItem(), BigInteger.ZERO);
            if (due.signum() <= 0) return false;
            int offer = due.min(BigInteger.valueOf(stack.getCount())).intValueExact();
            int paid = addOn.repayFromPickup(player, stack.getItem(), offer);
            if (paid < 0 || paid > offer) throw new IllegalStateException("Repayment exceeds the pickup offer");
            stack.shrink(paid);
            return paid > 0;
        } catch (RuntimeException e) {
            LOGGER.warn("Creative Backpack debt provider failed during pickup", e);
            return false;
        }
    }

    static void send(ServerPlayer player, long token) {
        var addOn = provider;
        if (addOn == null) return;
        try {
            var balances = Map.copyOf(addOn.balances(player));
            BackpackServer.sendView(player, new BackpackPackets.Stock(BackpackPackets.DEBT_RESET, token, ItemStack.EMPTY, "", false));
            for (var entry : balances.entrySet()) {
                var item = entry.getKey();
                if (entry.getValue().signum() <= 0 || BuiltInRegistries.ITEM.get(BuiltInRegistries.ITEM.getKey(item)) != item)
                    continue;
                var stack = item.getDefaultInstance();
                if (stack.isEmpty() || !item.isEnabled(player.level().enabledFeatures())) continue;
                String amount = entry.getValue().toString();
                // Leave room for the network UTF length limit; the full balance remains server-side.
                if (amount.length() > 32767) amount = amount.substring(0, 8) + "e" + (amount.length() - 8);
                BackpackServer.sendView(player, new BackpackPackets.Stock(BackpackPackets.DEBT_ITEM, token, stack, amount, false));
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Creative Backpack could not synchronize debt balances", e);
        }
    }
}
