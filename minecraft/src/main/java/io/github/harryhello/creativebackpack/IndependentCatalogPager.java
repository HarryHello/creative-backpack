package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.util.Map;
import io.github.harryhello.creativebackpack.core.CatalogPageCache;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerPlayer;

/** Expand only enough physical independent items to cover the requested page. */
final class IndependentCatalogPager {
    private static final Map<ServerPlayer, Integer> LAST_PAGE = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    static boolean allowRequest(ServerPlayer player) {
        int tick = player.serverLevel().getServer().getTickCount();
        Integer previous = LAST_PAGE.put(player, tick);
        return previous == null || previous != tick;
    }

    record Window(List<ItemStack> items, int exactSize) {}

    static Window read(Iterable<Map.Entry<StackKey, BigInteger>> entries, int page, String query) {
        var items = new ArrayList<ItemStack>(CatalogPageCache.PAGE_SIZE);
        BigInteger skip = BigInteger.valueOf((long) page * CatalogPageCache.PAGE_SIZE);
        BigInteger size = BigInteger.ZERO;
        String[] terms = query.strip().toLowerCase(Locale.ROOT).split("\n", -1);
        String filter = terms[0];
        Set<String> aliases = new HashSet<>();
        for (int i = 1; i < Math.min(terms.length, 65); i++) aliases.add(terms[i]);
        for (var entry : entries) {
            var quantity = entry.getValue();
            if (quantity.signum() <= 0) continue;
            var sample = entry.getKey().stack(1);
            if (IndependentDisplayGroups.groupsExactCopies(sample) || !matches(sample, filter, aliases)) continue;
            size = size.add(quantity);
            if (skip.compareTo(quantity) >= 0) {
                skip = skip.subtract(quantity);
                continue;
            }
            var remainder = quantity.subtract(skip);
            skip = BigInteger.ZERO;
            int take = remainder.min(BigInteger.valueOf(CatalogPageCache.PAGE_SIZE - items.size())).intValueExact();
            for (int i = 0; i < take; i++) items.add(sample);
            if (remainder.compareTo(BigInteger.valueOf(take)) > 0) return new Window(items, -1);
        }
        return new Window(items, size.min(BigInteger.valueOf(CatalogPageCache.MAX_SLOTS)).intValueExact());
    }

    private static boolean matches(ItemStack sample, String filter, Set<String> aliases) {
        if (filter.isEmpty()) return true;
        if (filter.startsWith("#")) {
            String name = filter.substring(1).strip();
            return sample.getTags().anyMatch(tag -> tag.location().toString().contains(name));
        }
        String id = BuiltInRegistries.ITEM.getKey(sample.getItem()).toString();
        return aliases.contains(id) || id.contains(filter)
            || sample.getHoverName().getString().toLowerCase(Locale.ROOT).contains(filter);
    }

    private IndependentCatalogPager() {}
}
