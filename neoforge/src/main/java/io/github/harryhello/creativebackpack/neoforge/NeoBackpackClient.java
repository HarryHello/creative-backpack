package io.github.harryhello.creativebackpack.neoforge;

import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.client.BackpackKey;
import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.neoforge.client.event.ScreenEvent;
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

    @EventBusSubscriber(modid = "creative_backpack", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModEvents {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) {
            event.register(BackpackKey.OPEN_KEY);
            event.register(BackpackKey.STASH_KEY);
            event.register(BackpackKey.AUTO_KEY);
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var game = Minecraft.getInstance();
        // The payload registrar requires the mod at both ends of the connection.
        BackpackKey.tick(game, game.getConnection() != null, PacketDistributor::sendToServer);
    }

    @SubscribeEvent public static void render(ScreenEvent.Render.Post event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen)
            BackpackPanel.render(screen, event.getGuiGraphics(), event.getMouseX(), event.getMouseY(),
                screen.getGuiLeft(), screen.getGuiTop(), screen.getXSize());
    }

    @SubscribeEvent public static void key(ScreenEvent.KeyPressed.Pre event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen
            && BackpackPanel.key(screen, screen.getSlotUnderMouse(), event.getKeyCode(), event.getScanCode(), event.getModifiers()))
            event.setCanceled(true);
    }

    @SubscribeEvent public static void mouse(ScreenEvent.MouseButtonPressed.Pre event) {
        if (BackpackPanel.mouse(event.getScreen(), event.getMouseX(), event.getMouseY(), event.getButton()))
            event.setCanceled(true);
    }

    @SubscribeEvent public static void release(ScreenEvent.MouseButtonReleased.Pre event) {
        if (BackpackPanel.release(event.getScreen(), event.getButton())) event.setCanceled(true);
    }
}
