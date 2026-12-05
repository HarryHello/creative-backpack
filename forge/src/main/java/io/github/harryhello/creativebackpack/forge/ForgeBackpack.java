package io.github.harryhello.creativebackpack.forge;

import io.github.harryhello.creativebackpack.BackpackPackets.Action;
import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.BackpackServer;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.SimpleChannel;

@Mod("creative_backpack")
public final class ForgeBackpack {
    static final SimpleChannel CHANNEL = ChannelBuilder.named("creative_backpack:network")
        .networkProtocolVersion(13).simpleChannel();

    public ForgeBackpack() {
        io.github.harryhello.creativebackpack.BackpackPolicy.load(net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get());
        CHANNEL.messageBuilder(Action.class, NetworkDirection.PLAY_TO_SERVER).codec(Action.CODEC)
            .consumerMainThread((action, context) -> {
                var player = context.getSender();
                if (player != null) BackpackServer.handle(player, action);
            }).add();
        CHANNEL.messageBuilder(Stock.class, NetworkDirection.PLAY_TO_CLIENT).codec(Stock.CODEC)
            .consumerMainThread((stock, context) -> ForgeBackpackClient.receive(stock)).add();
        CHANNEL.build();
        BackpackServer.bindTransport(player -> true,
            (player, stock) -> CHANNEL.send(stock, PacketDistributor.PLAYER.with(player)));
    }
}
