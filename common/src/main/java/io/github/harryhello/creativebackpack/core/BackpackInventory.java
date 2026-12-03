package io.github.harryhello.creativebackpack.core;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntUnaryOperator;
import java.util.function.Consumer;

/**
 * One storage scope. Call from the owning game/server thread.
 * A key represents an item plus all of its stack components, never just its item ID.
 */
public final class BackpackInventory<K> {
    private final Map<K, BigInteger> counts = new LinkedHashMap<>();
    private final Consumer<K> changed;

    public BackpackInventory() { this(key -> {}); }
    public BackpackInventory(Consumer<K> changed) { this.changed = Objects.requireNonNull(changed); }

    public BigInteger count(K key) {
        return counts.getOrDefault(Objects.requireNonNull(key), BigInteger.ZERO);
    }

    public void deposit(K key, BigInteger quantity) {
        Objects.requireNonNull(key);
        Objects.requireNonNull(quantity);
        if (quantity.signum() <= 0) throw new IllegalArgumentException("Deposit must be positive");
        counts.merge(key, quantity, BigInteger::add);
        changed.accept(key);
    }

    /** Apply an already authorized batch; validate all resulting counts before mutating anything. */
    public void applyDeltas(Map<K, BigInteger> deltas) {
        var balances = new LinkedHashMap<K, BigInteger>();
        deltas.forEach((key, delta) -> {
            var balance = count(key).add(delta);
            if (balance.signum() < 0) throw new IllegalArgumentException("Negative stock");
            balances.put(key, balance);
        });
        balances.forEach((key, balance) -> {
            if (balance.equals(count(key))) return;
            if (balance.signum() == 0) counts.remove(key);
            else counts.put(key, balance);
            changed.accept(key);
        });
    }

    /**
     * Offers at most one legal stack to the destination. The callback must return the actual
     * number accepted (including zero) and must not mutate this ledger or throw after inserting.
     */
    public int withdraw(K key, int requested, int maxStackSize, IntUnaryOperator insert) {
        if (requested <= 0 || maxStackSize <= 0) throw new IllegalArgumentException("Invalid stack size");
        Objects.requireNonNull(insert);
        BigInteger balance = count(key);
        int offered = balance.min(BigInteger.valueOf(Math.min(requested, maxStackSize))).intValueExact();
        if (offered == 0) return 0;
        int accepted = insert.applyAsInt(offered);
        if (accepted < 0 || accepted > offered) throw new IllegalStateException("Invalid insertion result");
        if (accepted > 0) {
            BigInteger remainder = balance.subtract(BigInteger.valueOf(accepted));
            if (remainder.signum() == 0) counts.remove(key);
            else counts.put(key, remainder);
            changed.accept(key);
        }
        return accepted;
    }

    /** Catalog right-click requests exactly one item; left-click requests one legal stack. */
    public int pickUp(K key, int maxStackSize, boolean single, IntUnaryOperator insert) {
        return withdraw(key, single ? 1 : maxStackSize, maxStackSize, insert);
    }

    /** Ordered, non-mutable live view; iterate only on the owning server thread. */
    public Iterable<Map.Entry<K, BigInteger>> orderedEntries() {
        return java.util.Collections.unmodifiableMap(counts).entrySet();
    }

    public Map<K, BigInteger> snapshot() {
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(counts));
    }
}
