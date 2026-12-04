package io.github.harryhello.creativebackpack.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenLayout {
    @Accessor("leftPos") int creativeBackpack$left();
    @Accessor("leftPos") void creativeBackpack$left(int value);
    @Accessor("topPos") int creativeBackpack$top();
    @Accessor("imageWidth") int creativeBackpack$width();
    @Accessor("imageHeight") int creativeBackpack$height();
}
