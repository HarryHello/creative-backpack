package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.WeakHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;

/** Bounded display-order snapshots; never changes the stock ledger, and never sorts physical copies. */
final class IndependentSortSnapshot {
    static final int MAX_VARIANTS = 1024;
    private static final int MAX_SNAPSHOTS = 8;
    private static final Map<ServerPlayer, Snapshot> CACHE = new WeakHashMap<>();

    private record Stamp(BackpackStorage bag, long revision) {}
    private record Snapshot(long session, List<Stamp> stamps, List<Map.Entry<StackKey, BigInteger>> sorted) {}
    private record Ordered(Map.Entry<StackKey, BigInteger> stock, String id, String name) {}

    private IndependentSortSnapshot() {}

    static List<Map.Entry<StackKey, BigInteger>> get(ServerPlayer player, long session, List<BackpackStorage> bags,
                                                        Iterable<Map.Entry<StackKey, BigInteger>> entries) {
        var stamps = bags.stream().map(bag -> new Stamp(bag, bag.independentRevision())).toList();
        synchronized (CACHE) {
            var cached = CACHE.get(player);
            if (cached != null && cached.session() == session && cached.stamps().equals(stamps)) return cached.sorted();
        }
        var sorted = sort(entries, MAX_VARIANTS);
        synchronized (CACHE) {
            CACHE.put(player, new Snapshot(session, stamps, sorted));
            if (CACHE.size() > MAX_SNAPSHOTS) CACHE.remove(CACHE.keySet().iterator().next());
        }
        return sorted;
    }

    static List<Map.Entry<StackKey, BigInteger>> sort(Iterable<Map.Entry<StackKey, BigInteger>> entries, int limit) {
        var sorted = new ArrayList<Ordered>();
        for (var entry : entries) {
            if (entry.getValue().signum() <= 0) continue;
            if (sorted.size() == limit) return null;
            var stack = entry.getKey().stack(1);
            sorted.add(new Ordered(Map.entry(entry.getKey(), entry.getValue()),
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                stack.getHoverName().getString().toLowerCase(Locale.ROOT)));
        }
        // TimSort is stable: exact-name variants and source ties preserve normal iteration order.
        sorted.sort(Comparator.comparing(Ordered::id).thenComparing(Ordered::name));
        return sorted.stream().map(Ordered::stock).toList();
    }
}
