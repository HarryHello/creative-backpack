package io.github.harryhello.creativebackpack;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.Items;

/** Display-only policy: never changes the stored item identity or its vanilla stack limit. */
public final class IndependentDisplayGroups {
    private IndependentDisplayGroups() {}

    public static boolean groupsExactCopies(ItemStack stack) {
        if (!stack.is(Items.ENCHANTED_BOOK)) return false;
        var patch = stack.getComponentsPatch().entrySet();
        if (patch.size() != 1 || patch.iterator().next().getKey() != DataComponents.STORED_ENCHANTMENTS)
            return false;
        var enchantments = stack.get(DataComponents.STORED_ENCHANTMENTS);
        if (enchantments == null || enchantments.size() != 1) return false;
        var single = enchantments.entrySet().iterator().next();
        int max = single.getKey().value().getMaxLevel();
        if (single.getIntValue() != max) return false;
        var canonical = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(single.getKey(), max));
        return ItemStack.isSameItemSameComponents(stack, canonical);
    }
}
