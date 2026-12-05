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
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A native screen widget, positioned after the host menu and other widgets have been laid out. */
final class BackpackToggleButton extends AbstractButton {
    private static final ItemStack ICON = new ItemStack(Items.CHEST);
    private final AbstractContainerScreen<?> screen;

    private BackpackToggleButton(AbstractContainerScreen<?> screen) {
        super(0, 0, 20, 18, Component.translatable("key.creative_backpack.open"));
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

    @Override protected void renderWidget(GuiGraphics gui, int mouseX, int mouseY, float tick) {
        boolean highlighted = isHoveredOrFocused();
        var sprite = RecipeBookComponent.RECIPE_BUTTON_SPRITES.get(active, highlighted);
        gui.pose().pushPose();
        try {
            gui.pose().translate(getX(), getY(), 0);
            gui.pose().scale(getWidth() / 20f, getHeight() / 18f, 1);
            gui.blitSprite(sprite, 0, 0, 20, 18);
            // Replace only the green book inside the vanilla inventory button's beveled frame.
            gui.fill(2, 2, 18, 16, highlighted ? 0xff8892c9 : 0xffc6c6c6);
            gui.pose().translate(10f, 9f, 0);
            gui.pose().scale(0.875f, 0.875f, 1);
            gui.renderItem(ICON, -8, -8);
        } finally {
            gui.pose().popPose();
        }
    }
}
