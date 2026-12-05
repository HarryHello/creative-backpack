package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.function.BiConsumer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

/** Catalog counts can include vanilla max-level books without moving their exact keys out of variant storage. */
final class CatalogStock {
    private CatalogStock() {}

    static boolean grouped(StackKey key) {
        return !key.individual() || IndependentDisplayGroups.groupsExactCopies(key.stack(1));
    }

    static void maxBooks(RegistryAccess registries, BackpackStorage bag, BiConsumer<StackKey, BigInteger> accept) {
        registries.lookup(Registries.ENCHANTMENT).ifPresent(registry -> registry.listElements().forEach(enchantment -> {
            var item = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(enchantment, enchantment.value().getMaxLevel()));
            var key = new StackKey(item);
            BigInteger amount = bag.count(key); // exact SQL point lookup keeps the independent ledger lazy
            if (amount.signum() > 0) accept.accept(key, amount);
        }));
    }
}
