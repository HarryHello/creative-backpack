package io.github.harryhello.creativebackpack.core;

import java.util.List;

public final class CatalogPageCacheTest {
    private static void check(boolean result, String problem) {
        if (!result) throw new AssertionError(problem);
    }

    public static void main(String[] args) {
        var pages = new CatalogPageCache<String>();
        check(pages.wants(0) && !pages.wants(1), "load only the first unknown page");
        pages.put(0, List.of("zero"), -1);
        check(pages.size() == 90 && pages.wants(1) && !pages.wants(2), "preload a following page only if known");
        check("zero".equals(pages.get(0)) && pages.get(45) == null, "unloaded cells are empty, not neighboring entries");
        pages.put(1, List.of("last"), 46);
        check(pages.size() == 46 && "last".equals(pages.get(45)) && pages.get(46) == null, "terminal count clips the scrollbar");
        pages.put(0, List.of("again"), -1);
        check(pages.size() == 46, "a cached early page must not forget the known total");
        pages.invalidate();
        check(pages.size() == 46 && pages.wants(1) && pages.get(45) == null, "keep position but discard stale entries");
        pages.put(0, List.of("replacement"), 1);
        check(pages.size() == 1 && !pages.wants(1), "after stock changes the exact total can shrink");
        pages.clear();
        for (int i = 0; i < 8; i++) pages.put(i, List.of(Integer.toString(i)), -1);
        check(pages.get(0) == null && pages.get(45) == null && "2".equals(pages.get(90)), "bounded cache evicts oldest pages");
        System.out.println("CatalogPageCache: 8 checks passed");
    }
}
