package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

final class IndependentDisplayGroupsTest {
    static void verify(HolderLookup.Provider registries) {
        var enchantments = registries.lookupOrThrow(Registries.ENCHANTMENT);
        var sharp = enchantments.getOrThrow(Enchantments.SHARPNESS);
        int max = sharp.value().getMaxLevel();
        var canonical = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(sharp, max));
        var lower = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(sharp, max - 1));
        var named = canonical.copy();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Treasured Book"));
        var multi = canonical.copy();
        var extras = new ItemEnchantments.Mutable(canonical.get(DataComponents.STORED_ENCHANTMENTS));
        var unbreaking = enchantments.getOrThrow(Enchantments.UNBREAKING);
        extras.set(unbreaking, unbreaking.value().getMaxLevel());
        multi.set(DataComponents.STORED_ENCHANTMENTS, extras.toImmutable());
        var hidden = canonical.copy();
        hidden.set(DataComponents.STORED_ENCHANTMENTS,
            canonical.get(DataComponents.STORED_ENCHANTMENTS).withTooltip(false));

        check(IndependentDisplayGroups.groupsExactCopies(canonical), "vanilla plain single max enchantment groups in the ordinary catalog");
        check(!IndependentDisplayGroups.groupsExactCopies(lower)
            && !IndependentDisplayGroups.groupsExactCopies(multi)
            && !IndependentDisplayGroups.groupsExactCopies(named)
            && !IndependentDisplayGroups.groupsExactCopies(hidden), "lower levels, multiple enchants, names and display metadata remain individual");
        check(new StackKey(canonical).individual() && canonical.getMaxStackSize() == 1,
            "classification is display-only; the physical SQL row and vanilla withdrawal limit do not change");
        var entries = List.of(Map.entry(new StackKey(canonical), BigInteger.TEN.pow(35)),
            Map.entry(new StackKey(lower), BigInteger.TWO), Map.entry(new StackKey(named), BigInteger.ONE),
            Map.entry(new StackKey(multi), BigInteger.TWO), Map.entry(new StackKey(hidden), BigInteger.ONE));
        for (String query : List.of("", "enchanted_book")) {
            var window = IndependentCatalogPager.read(entries, 0, query);
            check(window.exactSize() == 6 && window.items().size() == 6,
                "independent and combined search pages exclude only the catalog book");
            check(window.items().stream().noneMatch(IndependentDisplayGroups::groupsExactCopies),
                "groups are not duplicated in the independent or combined search appendix");
        }
        System.out.println("IndependentDisplayGroups: canonical max books group, other variants and vanilla stack limits preserved");
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
