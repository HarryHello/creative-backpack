package io.github.harryhello.creativebackpack.api;

import io.github.harryhello.creativebackpack.BackpackDebtPolicy;
import java.math.BigInteger;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

/** Optional integration for a server-side add-on that owns a debt ledger. */
public interface BackpackDebt {
    /** A read-only or detached map; only positive balances matter. Debt applies to every variant of an item. */
    Map<Item, BigInteger> balances(ServerPlayer player);

    /**
     * Atomically commit up to offered (positive) units against the current balance and return the
     * number committed, or zero. Never edit the item entity or the player's inventory here.
     * Return only after committing; if this throws, the offer is treated as unconsumed.
     */
    int repayFromPickup(ServerPlayer player, Item item, int offered);

    /** Install one provider once during mod initialization, on any loader. All callbacks run on the logical server thread. */
    static void register(BackpackDebt provider) { BackpackDebtPolicy.register(provider); }

    /** Call on the logical server thread after any balance change outside repayFromPickup. */
    static void refresh(ServerPlayer player) { BackpackDebtPolicy.refresh(player); }
}
