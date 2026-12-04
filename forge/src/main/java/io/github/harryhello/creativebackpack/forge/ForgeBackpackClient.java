package io.github.harryhello.creativebackpack.forge;

import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import io.github.harryhello.creativebackpack.client.BackpackKey;
import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraftforge.client.event.ScreenEvent;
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
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) { event.register(BackpackKey.OPEN_KEY); event.register(BackpackKey.STASH_KEY); event.register(BackpackKey.AUTO_KEY); }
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
