package io.github.harryhello.creativebackpack.fabric;

import io.github.harryhello.creativebackpack.BackpackPackets.Action;
import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.client.BackpackKey;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class FabricBackpackClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        KeyBindingHelper.registerKeyBinding(BackpackKey.OPEN_KEY);
        ClientPlayNetworking.registerGlobalReceiver(Stock.TYPE, (stock, context) -> BackpackKey.stock(stock));
        ClientTickEvents.END_CLIENT_TICK.register(game ->
            BackpackKey.tick(game, ClientPlayNetworking.canSend(Action.TYPE), ClientPlayNetworking::send));
    }
}
