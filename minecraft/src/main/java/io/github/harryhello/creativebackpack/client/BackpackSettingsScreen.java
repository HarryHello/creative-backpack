package io.github.harryhello.creativebackpack.client;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class BackpackSettingsScreen extends Screen {
    private final Screen parent;
    private final List<LocalToggle> localToggles;
    private Button auto, recipe;
    private Component localError;

    public record LocalToggle(Supplier<Component> label, BooleanSupplier toggleAndSave,
                              Component tooltip, Component saveError) {}

    public BackpackSettingsScreen(Screen parent) { this(parent, List.of()); }

    public BackpackSettingsScreen(Screen parent, List<LocalToggle> localToggles) {
        super(Component.translatable("creative_backpack.settings.title"));
        this.parent = parent;
        this.localToggles = List.copyOf(localToggles);
    }

    @Override protected void init() {
        int center = width / 2;
        int y = anchor();
        auto = addRenderableWidget(Button.builder(BackpackKey.autoPickupLabel(), b -> BackpackKey.toggleAutoPickup())
            .bounds(center - 100, y, 200, 20).build());
        recipe = addRenderableWidget(Button.builder(BackpackKey.recipeLabel(), b -> BackpackKey.recipeSettings(true))
            .bounds(center - 100, y + 22, 200, 20).build());
        for (int i = 0; i < localToggles.size(); i++) {
            var toggle = localToggles.get(i);
            var button = addRenderableWidget(Button.builder(toggle.label().get(), b -> {
                localError = toggle.toggleAndSave().getAsBoolean() ? null : toggle.saveError();
                b.setMessage(toggle.label().get());
            }).bounds(center - 100, y + 46 + i * 22, 200, 20).build());
            button.setTooltip(Tooltip.create(toggle.tooltip()));
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
            .bounds(center - 100, y + 65 + localToggles.size() * 22, 200, 20).build());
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
        int hintY = anchor() + 45 + localToggles.size() * 22;
        var hint = localError == null ? Component.translatable("creative_backpack.settings.hint") : localError;
        gui.drawCenteredString(font, hint, width / 2, hintY, localError != null ? 0xffff7777 : 0xffdddddd);
    }

    private int anchor() { return Math.max(23, height / 2 - 33 - localToggles.size() * 11); }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
