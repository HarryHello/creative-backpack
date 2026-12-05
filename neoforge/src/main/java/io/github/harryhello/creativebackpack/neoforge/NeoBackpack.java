package io.github.harryhello.creativebackpack.neoforge;

import io.github.harryhello.creativebackpack.BackpackPackets.Action;
import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.BackpackServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Mod("creative_backpack")
public final class NeoBackpack {
    public NeoBackpack(IEventBus events) {
        io.github.harryhello.creativebackpack.BackpackPolicy.load(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get());
        events.addListener(NeoBackpack::payloads);
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("13");
        registrar.playToServer(Action.TYPE, Action.CODEC, (action, context) -> {
            if (context.player() instanceof ServerPlayer player)
                BackpackServer.handle(player, action);
        });
        registrar.playToClient(Stock.TYPE, Stock.CODEC, (stock, context) -> NeoBackpackClient.receive(stock));
        BackpackServer.bindTransport(player -> true, PacketDistributor::sendToPlayer);
    }
}
