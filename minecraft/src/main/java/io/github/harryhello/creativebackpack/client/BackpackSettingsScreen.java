package io.github.harryhello.creativebackpack.client;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class BackpackSettingsScreen extends Screen {
    private final Screen parent;
    private final LocalToggle localToggle;
    private Button auto, recipe;
    private boolean localUnsaved;

    public record LocalToggle(Supplier<Component> label, BooleanSupplier toggleAndSave,
                              Component tooltip, Component saveError) {}

    public BackpackSettingsScreen(Screen parent) { this(parent, null); }

    public BackpackSettingsScreen(Screen parent, LocalToggle localToggle) {
        super(Component.translatable("creative_backpack.settings.title"));
        this.parent = parent;
        this.localToggle = localToggle;
    }

    @Override protected void init() {
        int center = width / 2;
        int y = anchor();
        auto = addRenderableWidget(Button.builder(BackpackKey.autoPickupLabel(), b -> BackpackKey.toggleAutoPickup())
            .bounds(center - 100, y, 200, 20).build());
        recipe = addRenderableWidget(Button.builder(BackpackKey.recipeLabel(), b -> BackpackKey.recipeSettings(true))
            .bounds(center - 100, y + 26, 200, 20).build());
        if (localToggle != null) {
            var button = addRenderableWidget(Button.builder(localToggle.label().get(), b -> {
                localUnsaved = !localToggle.toggleAndSave().getAsBoolean();
                b.setMessage(localToggle.label().get());
                b.setTooltip(Tooltip.create(localUnsaved ? localToggle.saveError() : localToggle.tooltip()));
            }).bounds(center - 100, y + 52, 200, 20).build());
            button.setTooltip(Tooltip.create(localUnsaved ? localToggle.saveError() : localToggle.tooltip()));
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
            .bounds(center - 100, y + (localToggle == null ? 72 : 98), 200, 20).build());
        tick();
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
        gui.drawCenteredString(font, title, width / 2, anchor() - 20, 0xffffffff);
        int hintY = anchor() + (localToggle == null ? 54 : 80);
        var hint = localUnsaved ? localToggle.saveError() : Component.translatable("creative_backpack.settings.hint");
        gui.drawCenteredString(font, hint, width / 2, hintY, localUnsaved ? 0xffff7777 : 0xffdddddd);
    }

    private int anchor() { return Math.max(23, height / 2 - (localToggle == null ? 35 : 48)); }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
