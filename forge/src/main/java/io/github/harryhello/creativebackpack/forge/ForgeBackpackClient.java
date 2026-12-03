package io.github.harryhello.creativebackpack.forge;

import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.client.BackpackKey;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

@Mod.EventBusSubscriber(modid = "creative_backpack", value = Dist.CLIENT)
public final class ForgeBackpackClient {
    private ForgeBackpackClient() {}
    static void receive(Stock stock) { BackpackKey.stock(stock); }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent.Post event) {
        var game = Minecraft.getInstance();
        var listener = game.getConnection();
        BackpackKey.tick(game, listener != null && ForgeBackpack.CHANNEL.isRemotePresent(listener.getConnection()),
            action -> ForgeBackpack.CHANNEL.send(action, PacketDistributor.SERVER.noArg()));
    }

    @Mod.EventBusSubscriber(modid = "creative_backpack", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) { event.register(BackpackKey.OPEN_KEY); }
    }
}
