package io.github.harryhello.creativebackpack.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class BackpackSettingsScreen extends Screen {
    private final Screen parent;
    private Button auto, recipe;

    public BackpackSettingsScreen(Screen parent) {
        super(Component.translatable("creative_backpack.settings.title"));
        this.parent = parent;
    }

    @Override protected void init() {
        int center = width / 2;
        auto = addRenderableWidget(Button.builder(BackpackKey.autoPickupLabel(), b -> BackpackKey.toggleAutoPickup())
            .bounds(center - 100, height / 2 - 22, 200, 20).build());
        recipe = addRenderableWidget(Button.builder(BackpackKey.recipeLabel(), b -> BackpackKey.recipeSettings(true))
            .bounds(center - 100, height / 2 + 4, 200, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
            .bounds(center - 100, height / 2 + 50, 200, 20).build());
        BackpackKey.requestAutoPickup();
        BackpackKey.recipeSettings(false);
    }

    @Override public void tick() {
        auto.setMessage(BackpackKey.autoPickupLabel());
        auto.active = BackpackKey.canToggleAutoPickup();
        recipe.setMessage(BackpackKey.recipeLabel());
        recipe.active = BackpackKey.recipeToggleAllowed();
    }

    @Override public void render(GuiGraphics gui, int mx, int my, float delta) {
        super.render(gui, mx, my, delta);
        gui.drawCenteredString(font, title, width / 2, height / 2 - 52, 0xffffffff);
        gui.drawCenteredString(font, Component.translatable("creative_backpack.settings.hint"), width / 2, height / 2 + 32, 0xffdddddd);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
