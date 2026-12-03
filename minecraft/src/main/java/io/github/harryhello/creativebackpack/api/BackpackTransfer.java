package io.github.harryhello.creativebackpack.api;

import java.math.BigInteger;
import net.minecraft.world.item.ItemStack;

/**
 * A staged transfer for one shared bag. Use on the logical server thread, within a
 * single tick, and close it with try-with-resources. Nothing is applied until commit.
 */
public interface BackpackTransfer extends AutoCloseable {
    /** Exact count for this item's full components, including changes staged here. Ignores stack size. */
    BigInteger getCount(ItemStack sample);

    /** Stage up to one legal stack, returning a copy of the unaccepted remainder. Never consumes the argument. */
    ItemStack insert(ItemStack offered);

    /** Stage extraction of up to one legal stack with the sample's exact components. */
    ItemStack extract(ItemStack sample, int requested);

    /**
     * Apply all staged changes if access and observed stock are still valid. Returns
     * false on conflict, expiry or revoked access, without applying anything. Either
     * result ends this transaction. Do not deliver tentative outputs on failure.
     */
    boolean commit();

    /** Discard uncommitted changes; closing after commit does nothing. */
    @Override void close();
}
