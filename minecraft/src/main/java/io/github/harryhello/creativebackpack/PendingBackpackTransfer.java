package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.Set;
import io.github.harryhello.creativebackpack.api.BackpackTransfer;
import net.minecraft.world.item.ItemStack;

/** Only touches the addressed stack identities, not a snapshot of the entire backpack. */
final class PendingBackpackTransfer implements BackpackTransfer {
    private final BackpackStorage bag;
    private final BooleanSupplier onServerThread;
    private final BooleanSupplier valid;
    private final Consumer<Set<StackKey>> changed;
    private final Map<StackKey, BigInteger> before = new LinkedHashMap<>();
    private final Map<StackKey, BigInteger> staged = new LinkedHashMap<>();
    private boolean closed;

    PendingBackpackTransfer(BackpackStorage bag, BooleanSupplier onServerThread, BooleanSupplier valid,
                            Consumer<Set<StackKey>> changed) {
        this.bag = bag;
        this.onServerThread = onServerThread;
        this.valid = valid;
        this.changed = changed;
    }

    private void checkThread() {
        if (!onServerThread.getAsBoolean()) throw new IllegalStateException("Call on the logical server thread");
    }

    private void checkOpen() {
        checkThread();
        if (closed) throw new IllegalStateException("Backpack transfer already closed");
    }

    private BigInteger balance(StackKey key) {
        return staged.getOrDefault(key, before.computeIfAbsent(key, bag.ledger()::count));
    }

    @Override public BigInteger getCount(ItemStack sample) {
        checkOpen();
        return sample.isEmpty() ? BigInteger.ZERO : balance(new StackKey(sample));
    }

    @Override public ItemStack insert(ItemStack offered) {
        checkOpen();
        if (offered.isEmpty()) return ItemStack.EMPTY;
        var key = new StackKey(offered);
        int accepted = Math.min(offered.getCount(), key.individual() ? 1 : offered.getMaxStackSize());
        staged.put(key, balance(key).add(BigInteger.valueOf(accepted)));
        int left = offered.getCount() - accepted;
        return left == 0 ? ItemStack.EMPTY : offered.copyWithCount(left);
    }

    @Override public ItemStack extract(ItemStack sample, int requested) {
        checkOpen();
        if (sample.isEmpty() || requested <= 0) return ItemStack.EMPTY;
        var key = new StackKey(sample);
        var count = balance(key);
        int max = key.individual() ? 1 : sample.getMaxStackSize();
        int amount = count.min(BigInteger.valueOf(Math.min(max, requested))).intValueExact();
        if (amount == 0) return ItemStack.EMPTY;
        staged.put(key, count.subtract(BigInteger.valueOf(amount)));
        return key.stack(amount);
    }

    @Override public boolean commit() {
        checkOpen();
        closed = true;
        try {
            if (!valid.getAsBoolean()) return false;
            for (var entry : before.entrySet()) {
                if (!bag.ledger().count(entry.getKey()).equals(entry.getValue())) return false;
            }
            var deltas = new LinkedHashMap<StackKey, BigInteger>();
            staged.forEach((key, count) -> {
                var delta = count.subtract(before.get(key));
                if (delta.signum() != 0) deltas.put(key, delta);
            });
            if (!deltas.isEmpty()) {
                bag.ledger().applyDeltas(deltas);
                bag.setDirty();
                changed.accept(deltas.keySet());
            }
            return true;
        } finally {
            clear();
        }
    }

    @Override public void close() {
        checkThread();
        closed = true;
        clear();
    }

    private void clear() {
        before.clear();
        staged.clear();
    }
}
