package io.github.harryhello.creativebackpack.mixin;

import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Slot.class)
public interface BackpackChestSlotPosition {
    @Mutable @Accessor("x") void creativeBackpack$slotX(int x);
    @Mutable @Accessor("y") void creativeBackpack$slotY(int y);
}
