package io.github.harryhello.creativebackpack.fabric;

import io.github.harryhello.creativebackpack.BackpackPackets.Action;
import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.client.BackpackKey;
import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class FabricBackpackClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        KeyBindingHelper.registerKeyBinding(BackpackKey.OPEN_KEY);
        KeyBindingHelper.registerKeyBinding(BackpackKey.STASH_KEY);
        KeyBindingHelper.registerKeyBinding(BackpackKey.AUTO_KEY);
        ScreenEvents.AFTER_INIT.register((game, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> container)) return;
            ScreenEvents.afterRender(screen).register((s, graphics, x, y, tick) ->
                BackpackPanel.render(s, graphics, x, y));
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scan, modifiers) ->
                !BackpackPanel.key(s, container.hoveredSlot, key, scan, modifiers));
            ScreenMouseEvents.allowMouseClick(screen).register((s, x, y, button) ->
                !BackpackPanel.mouse(s, x, y, button));
            ScreenMouseEvents.allowMouseRelease(screen).register((s, x, y, button) ->
                !BackpackPanel.release(s, button));
        });
        ClientPlayNetworking.registerGlobalReceiver(Stock.TYPE, (stock, context) -> {
            if (!FabricLitematicaCompat.accept(stock)) BackpackKey.stock(stock);
        });
        ClientTickEvents.END_CLIENT_TICK.register(game ->
            BackpackKey.tick(game, ClientPlayNetworking.canSend(Action.TYPE), ClientPlayNetworking::send));
    }
}
