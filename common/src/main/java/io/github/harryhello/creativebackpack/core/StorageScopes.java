package io.github.harryhello.creativebackpack.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Entry mechanisms may resolve to the same storage scope, or to separate ones. */
public final class StorageScopes<S, K> {
    private final Map<S, BackpackInventory<K>> stores = new HashMap<>();

    public BackpackInventory<K> inventory(S scope) {
        return stores.computeIfAbsent(Objects.requireNonNull(scope), ignored -> new BackpackInventory<>());
    }
}
