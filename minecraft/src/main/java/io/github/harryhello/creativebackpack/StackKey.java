package io.github.harryhello.creativebackpack;

import net.minecraft.world.item.ItemStack;

/** Identity includes Minecraft's full data-component patch; the count is stored separately. */
public final class StackKey {
    private final ItemStack sample;
    private final int hash;

    public StackKey(ItemStack sample) {
        if (sample.isEmpty()) throw new IllegalArgumentException("Empty stack");
        this.sample = sample.copyWithCount(1);
        this.hash = ItemStack.hashItemAndComponents(this.sample);
    }

    public ItemStack stack(int amount) { return sample.copyWithCount(amount); }

    @Override public int hashCode() { return hash; }
    @Override public boolean equals(Object other) {
        return other instanceof StackKey key && ItemStack.isSameItemSameComponents(sample, key.sample);
    }
}
