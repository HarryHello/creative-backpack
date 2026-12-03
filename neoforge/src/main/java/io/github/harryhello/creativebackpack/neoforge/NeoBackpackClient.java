package io.github.harryhello.creativebackpack.neoforge;

import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.client.BackpackKey;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "creative_backpack", value = Dist.CLIENT)
public final class NeoBackpackClient {
    private NeoBackpackClient() {}
    static void receive(Stock stock) { BackpackKey.stock(stock); }

    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) { event.register(BackpackKey.OPEN_KEY); }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var game = Minecraft.getInstance();
        // The payload registrar requires the mod at both ends of the connection.
        BackpackKey.tick(game, game.getConnection() != null, PacketDistributor::sendToServer);
    }
}
