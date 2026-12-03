package io.github.harryhello.creativebackpack.core;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntUnaryOperator;

/**
 * One storage scope. Call from the owning game/server thread.
 * A key represents an item plus all of its stack components, never just its item ID.
 */
public final class BackpackInventory<K> {
    private final Map<K, BigInteger> counts = new LinkedHashMap<>();

    public BigInteger count(K key) {
        return counts.getOrDefault(Objects.requireNonNull(key), BigInteger.ZERO);
    }

    public void deposit(K key, BigInteger quantity) {
        Objects.requireNonNull(key);
        Objects.requireNonNull(quantity);
        if (quantity.signum() <= 0) throw new IllegalArgumentException("Deposit must be positive");
        counts.merge(key, quantity, BigInteger::add);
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
        }
        return accepted;
    }

    /** Right-click takes the larger half of one visible stack, never half the ledger. */
    public int pickUp(K key, int maxStackSize, boolean split, IntUnaryOperator insert) {
        if (maxStackSize <= 0) throw new IllegalArgumentException("Invalid stack size");
        int visible = count(key).min(BigInteger.valueOf(maxStackSize)).intValueExact();
        if (visible == 0) return 0;
        int amount = split ? (visible - 1) / 2 + 1 : visible;
        return withdraw(key, amount, maxStackSize, insert);
    }

    public Map<K, BigInteger> snapshot() {
        return Map.copyOf(counts);
    }
}
