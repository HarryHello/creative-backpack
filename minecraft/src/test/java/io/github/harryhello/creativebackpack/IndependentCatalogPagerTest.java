package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class IndependentCatalogPagerTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        verify();
    }

    static void verify() {
        var drill = new ItemStack(Items.DIAMOND_PICKAXE);
        drill.setDamageValue(5);
        drill.set(DataComponents.CUSTOM_NAME, Component.literal("蓝钻"));
        var axe = new ItemStack(Items.IRON_AXE);
        axe.setDamageValue(4);
        var entries = List.of(Map.entry(new StackKey(drill), BigInteger.valueOf(44)),
            Map.entry(new StackKey(axe), BigInteger.valueOf(4)));
        var first = IndependentCatalogPager.read(entries, 0, "");
        check(first.items().size() == 45 && first.exactSize() == -1, "first page is full and more items exist");
        check(ItemStack.isSameItemSameComponents(drill, first.items().get(43))
            && ItemStack.isSameItemSameComponents(axe, first.items().get(44)), "page boundary preserves the exact component identities");
        var last = IndependentCatalogPager.read(entries, 1, "");
        check(last.items().size() == 3 && last.exactSize() == 48, "last page includes an exact scroll extent");
        var past = IndependentCatalogPager.read(entries, 19, "");
        check(past.items().isEmpty() && past.exactSize() == 48, "past end after a mutation can clamp scroll position");
        check(IndependentCatalogPager.read(entries, 0, "蓝钻").exactSize() == 44, "match literal Unicode custom name");
        check(IndependentCatalogPager.read(entries, 0, "鑽石鎬\nminecraft:diamond_pickaxe").exactSize() == 44,
            "localized aliases match the underlying item without dropping components");
        check(IndependentCatalogPager.read(entries, 0, "absent").exactSize() == 0, "empty query result");
        var enormous = List.of(Map.entry(new StackKey(drill), BigInteger.TEN.pow(35)));
        var sparse = IndependentCatalogPager.read(enormous, 1_000_000, "diamond_pickaxe");
        check(sparse.items().size() == 45 && sparse.exactSize() == -1, "do not expand unbounded counts to find a later window");
        var otherDrill = drill.copy();
        otherDrill.set(DataComponents.CUSTOM_NAME, Component.literal("Alpha"));
        var original = List.of(entries.get(1), entries.get(0), Map.entry(new StackKey(otherDrill), BigInteger.TEN.pow(35)));
        var sorted = IndependentSortSnapshot.sort(original, 3);
        check(sorted.size() == 3 && sorted.get(0).getKey().equals(new StackKey(otherDrill)) &&
                sorted.get(1).equals(entries.get(0)) && sorted.get(2).equals(entries.get(1)),
            "sorting orders type and name but preserves variants and counts");
        check(original.get(0).equals(entries.get(1)) && sorted.get(0).getValue().equals(BigInteger.TEN.pow(35)),
            "display sorting does not change the original ledger or expand large quantities");
        check(IndependentSortSnapshot.sort(original, 2) == null,
            "over-limit variants fall back instead of silently omitting objects");
        check(IndependentCatalogPager.read(sorted, 0, "蓝钻").exactSize() == 44,
            "search over sorted page still matches the exact variant");
        System.out.println("IndependentCatalogPager: 12 checks passed");
    }

    private static void check(boolean result, String problem) {
        if (!result) throw new AssertionError(problem);
    }
}
