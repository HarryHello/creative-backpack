package io.github.harryhello.creativebackpack.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenLayout {
    @Accessor("leftPos") int creativeBackpack$left();
    @Accessor("leftPos") void creativeBackpack$left(int value);
    @Accessor("topPos") int creativeBackpack$top();
    @Accessor("topPos") void creativeBackpack$top(int value);
    @Accessor("imageWidth") int creativeBackpack$width();
    @Accessor("imageWidth") void creativeBackpack$width(int value);
    @Accessor("imageHeight") int creativeBackpack$height();
    @Accessor("imageHeight") void creativeBackpack$height(int value);
    @Accessor("titleLabelX") int creativeBackpack$titleX();
    @Accessor("titleLabelY") int creativeBackpack$titleY();
    @Accessor("inventoryLabelX") int creativeBackpack$inventoryTitleX();
    @Accessor("inventoryLabelY") int creativeBackpack$inventoryTitleY();
    @Accessor("playerInventoryTitle") Component creativeBackpack$inventoryTitle();
}
