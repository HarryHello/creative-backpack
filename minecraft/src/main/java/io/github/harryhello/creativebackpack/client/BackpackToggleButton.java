package io.github.harryhello.creativebackpack.client;

import java.util.ArrayList;
import io.github.harryhello.creativebackpack.core.SidebarButtonPlacement;
import io.github.harryhello.creativebackpack.core.SidebarButtonPlacement.Rect;
import io.github.harryhello.creativebackpack.mixin.ContainerScreenLayout;
import io.github.harryhello.creativebackpack.mixin.ScreenWidgetAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A native screen widget, positioned after the host menu and other widgets have been laid out. */
final class BackpackToggleButton extends AbstractButton {
    private static final ItemStack ICON = new ItemStack(Items.CHEST);
    private final AbstractContainerScreen<?> screen;

    private BackpackToggleButton(AbstractContainerScreen<?> screen) {
        super(0, 0, 18, 18, Component.translatable("key.creative_backpack.open"));
        this.screen = screen;
        visible = false;
        setTooltip(Tooltip.create(getMessage()));
    }

    static void place(AbstractContainerScreen<?> screen, boolean supported) {
        BackpackToggleButton button = null;
        var occupied = new ArrayList<Rect>();
        for (var child : screen.children()) {
            if (child instanceof BackpackToggleButton existing) button = existing;
            else if (child instanceof AbstractWidget other && other.visible)
                occupied.add(new Rect(other.getX(), other.getY(), other.getWidth(), other.getHeight()).grow(2));
        }
        if (!supported) {
            if (button != null) button.setPlacement(null);
            return;
        }

        var layout = (ContainerScreenLayout) screen;
        int left = layout.creativeBackpack$left(), top = layout.creativeBackpack$top();
        for (var slot : screen.getMenu().slots) {
            if (slot.y < 27 && slot.isActive()) occupied.add(new Rect(left + slot.x - 1, top + slot.y - 1, 18, 18));
        }
        var font = Minecraft.getInstance().font;
        reserveLabel(occupied, font, screen.getTitle(),
            left + layout.creativeBackpack$titleX(), top + layout.creativeBackpack$titleY());
        reserveLabel(occupied, font, layout.creativeBackpack$inventoryTitle(),
            left + layout.creativeBackpack$inventoryTitleX(), top + layout.creativeBackpack$inventoryTitleY());

        var rect = SidebarButtonPlacement.find(new Rect(left, top, layout.creativeBackpack$width(), layout.creativeBackpack$height()),
            new Rect(0, 0, screen.width, screen.height), occupied);
        if (button == null && rect != null) {
            button = new BackpackToggleButton(screen);
            ((ScreenWidgetAccess) screen).creativeBackpack$addWidget(button);
        }
        if (button != null) button.setPlacement(rect);
    }

    private static void reserveLabel(ArrayList<Rect> occupied, Font font, Component label, int x, int y) {
        if (label != null && !label.getString().isEmpty())
            occupied.add(new Rect(x, y, font.width(label), font.lineHeight).grow(2));
    }

    private void setPlacement(Rect rect) {
        visible = active = rect != null;
        if (rect == null) {
            if (screen.getFocused() == this) screen.setFocused(null);
            return;
        }
        setPosition(rect.x(), rect.y());
        setWidth(rect.width());
        setHeight(rect.height());
    }

    @Override public void onPress() { BackpackPanel.toggle(screen); }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }

    @Override public void renderString(GuiGraphics gui, Font font, int color) {
        // Keep the native button frame, sound, tooltip, focus and narration, but draw an icon instead of text.
        gui.pose().pushPose();
        try {
            gui.pose().translate(getX() + getWidth() / 2f, getY() + getHeight() / 2f, 0);
            float scale = getWidth() >= 18 ? 0.875f : 0.625f;
            gui.pose().scale(scale, scale, 1);
            gui.renderItem(ICON, -8, -8);
        } finally {
            gui.pose().popPose();
        }
    }
}
