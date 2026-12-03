package io.github.harryhello.creativebackpack.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackKey {
    private BackpackKey() {}
    public static final KeyMapping OPEN_KEY = new KeyMapping("key.creative_backpack.open",
        InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_B, "key.categories.creative_backpack");
    public static final KeyMapping STASH_KEY = new KeyMapping("key.creative_backpack.stash",
        InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_G, "key.categories.creative_backpack");
    private static Consumer<Action> transport;

    static boolean connected() { return transport != null; }

    public static void tick(Minecraft game, boolean connected, Consumer<Action> send) {
        transport = connected && game.player != null ? send : null;
        BackpackPanel.tick(game.screen);
        while (STASH_KEY.consumeClick()) {}
        while (OPEN_KEY.consumeClick()) {
            if (transport == null || game.gameMode == null || game.screen != null
                || game.gameMode.getPlayerMode() != GameType.SURVIVAL) continue;
            send.accept(new Action(OPEN, 0, 0, false, ItemStack.EMPTY));
        }
    }

    static void send(Action action) {
        if (transport != null && Minecraft.getInstance().getConnection() != null) transport.accept(action);
    }

    public static void stock(Stock stock) {
        var game = Minecraft.getInstance();
        game.execute(() -> {
            if (BackpackPanel.accept(stock)) return;
            if (stock.kind() == SHOW) {
                if (transport == null || game.player == null || game.gameMode == null
                    || game.gameMode.getPlayerMode() != GameType.SURVIVAL
                    || (game.screen != null && !(game.screen instanceof BackpackScreen))) {
                    send(new Action(CLOSE, stock.session(), 0, false, ItemStack.EMPTY));
                    return;
                }
                game.setScreen(new BackpackScreen(game.player, stock.session(), BackpackKey::send));
            } else if (game.screen instanceof BackpackScreen screen && screen.session() == stock.session()) {
                if (stock.kind() == HIDE) screen.onClose();
                else screen.accept(stock);
            }
        });
    }
}
