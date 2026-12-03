package io.github.harryhello.creativebackpack.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackKey {
    private BackpackKey() {}
    public static final KeyMapping OPEN_KEY = new KeyMapping("key.creative_backpack.open",
        InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_B, "key.categories.creative_backpack");

    public static void tick(Minecraft game, boolean connected, Consumer<Action> send) {
        while (OPEN_KEY.consumeClick()) {
            if (!connected || game.player == null || game.gameMode == null || game.screen != null
                || game.gameMode.getPlayerMode() != net.minecraft.world.level.GameType.SURVIVAL) continue;
            game.setScreen(new BackpackScreen(game.player, send));
            send.accept(new Action(OPEN, 0, false, ItemStack.EMPTY));
        }
    }

    public static void stock(Stock stock) {
        var game = Minecraft.getInstance();
        game.execute(() -> {
            if (game.screen instanceof BackpackScreen screen) screen.accept(stock);
        });
    }
}
