package io.github.harryhello.creativebackpack.fabric;

import io.github.harryhello.creativebackpack.BackpackPackets.Action;
import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.BackpackServer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

public final class FabricBackpack implements ModInitializer {
    @Override public void onInitialize() {
        PayloadTypeRegistry.playC2S().register(Action.TYPE, Action.CODEC);
        PayloadTypeRegistry.playS2C().register(Stock.TYPE, Stock.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Action.TYPE, (message, context) ->
            context.server().execute(() -> BackpackServer.handle(context.player(), message, context.responseSender()::sendPacket)));
    }
}
