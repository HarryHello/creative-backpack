package io.github.harryhello.creativebackpack.core;

import java.util.LinkedHashMap;
import java.util.List;

/** Bounded, index-addressable window over a stock query; unloaded cells are not actionable. */
public final class CatalogPageCache<T> {
    public static final int PAGE_SIZE = 45;
    public static final int MAX_SLOTS = Integer.MAX_VALUE - PAGE_SIZE;
    private final LinkedHashMap<Integer, List<T>> pages = new LinkedHashMap<>(8, 0.75f, true);
    private int available, exact = -1;

    public void clear() {
        pages.clear();
        available = 0;
        exact = -1;
    }

    public void invalidate() {
        pages.clear();
        // Preserve the last known scroll range on a stock mutation until the replacement arrives.
        exact = -1;
    }

    public boolean wants(int page) {
        return page >= 0 && (page == 0 || (long) page * PAGE_SIZE < (exact >= 0 ? exact : available))
            && !pages.containsKey(page);
    }

    public void put(int page, List<T> entries, int exactSlots) {
        pages.put(page, List.copyOf(entries));
        while (pages.size() > 6) pages.pollFirstEntry();
        if (exactSlots >= 0) {
            exact = Math.min(exactSlots, MAX_SLOTS);
            available = exact;
        } else if (exact < 0) {
            available = (int) Math.min(MAX_SLOTS, Math.max(available, ((long) page + 2) * PAGE_SIZE));
        }
    }

    public int size() { return exact >= 0 ? exact : available; }

    public T get(int index) {
        if (index < 0 || index >= size()) return null;
        var items = pages.get(index / PAGE_SIZE);
        int offset = index % PAGE_SIZE;
        return items == null || offset >= items.size() ? null : items.get(offset);
    }
}
