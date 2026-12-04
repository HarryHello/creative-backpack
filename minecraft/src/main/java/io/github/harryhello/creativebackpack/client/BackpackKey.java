package io.github.harryhello.creativebackpack.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackKey {
    private BackpackKey() {}
    public static final KeyMapping OPEN_KEY = new KeyMapping("key.creative_backpack.open",
        InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_B, "key.categories.creative_backpack");
    public static final KeyMapping STASH_KEY = new KeyMapping("key.creative_backpack.stash",
        InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_G, "key.categories.creative_backpack");
    public static final KeyMapping AUTO_KEY = new KeyMapping("key.creative_backpack.autopickup",
        InputConstants.Type.KEYSYM, org.lwjgl.glfw.GLFW.GLFW_KEY_H, "key.categories.creative_backpack");
    private static Consumer<Action> transport;
    private static String autoState = "unknown", recipeState = "unknown";
    private static boolean toggling;

    static boolean connected() { return transport != null; }

    static boolean canTransfer() {
        var mode = Minecraft.getInstance().gameMode;
        return mode != null && mode.getPlayerMode() != GameType.SPECTATOR;
    }

    public static void tick(Minecraft game, boolean connected, Consumer<Action> send) {
        transport = connected && game.player != null ? send : null;
        if (transport == null) {
            autoState = "unknown";
            recipeState = "unknown";
            toggling = false;
        }
        while (AUTO_KEY.consumeClick()) {
            if (game.screen == null) toggleAutoPickup();
        }
        BackpackPanel.tick(game.screen);
        ClientRecipeMaterials.tick(game);
        while (STASH_KEY.consumeClick()) {}
        while (OPEN_KEY.consumeClick()) {
            if (transport == null || game.gameMode == null || game.screen != null) continue;
            send.accept(new Action(OPEN, 0, 0, false, ItemStack.EMPTY));
        }
    }

    static void send(Action action) {
        if (transport != null && Minecraft.getInstance().getConnection() != null) transport.accept(action);
    }

    static Component autoPickupLabel() {
        return Component.translatable("creative_backpack.settings.auto." + autoState);
    }

    static boolean canToggleAutoPickup() { return connected() && !toggling && (autoState.equals("off") || autoState.equals("on")); }

    static void requestAutoPickup() {
        if (connected()) send(new Action(GET_AUTO_PICKUP, 0, 0, false, ItemStack.EMPTY));
    }

    static void toggleAutoPickup() {
        if (!connected() || toggling) return;
        toggling = true;
        send(new Action(SET_AUTO_PICKUP, 0, 0, false, ItemStack.EMPTY));
    }

    static void recipeSettings(boolean toggle) {
        if (connected()) send(new Action(toggle ? SET_RECIPE_SETTINGS : GET_RECIPE_SETTINGS, 0, 0, false, ItemStack.EMPTY));
    }

    static Component recipeLabel() {
        return Component.translatable("creative_backpack.settings.recipe." + recipeState);
    }

    static boolean recipeToggleAllowed() {
        return connected() && (recipeState.equals("on") || recipeState.equals("off"));
    }

    public static void stock(Stock stock) {
        var game = Minecraft.getInstance();
        game.execute(() -> {
            if (ClientRecipeMaterials.accept(stock)) return;
            if (stock.kind() == RECIPE_STATE) {
                recipeState = switch (stock.count()) {
                    case "on", "off", "locked" -> stock.count();
                    default -> "unknown";
                };
                return;
            }
            if (stock.kind() == AUTO_PICKUP_STATE) {
                autoState = switch (stock.count()) {
                    case "on", "off", "locked" -> stock.count();
                    default -> "unknown";
                };
                if (toggling && game.player != null) game.player.displayClientMessage(autoPickupLabel(), true);
                toggling = false;
                return;
            }
            if (BackpackPanel.accept(stock)) return;
            if (stock.kind() == SHOW || stock.kind() == VIEW_SHOW) {
                if (transport == null || game.player == null || game.gameMode == null
                    || (game.screen != null && !(game.screen instanceof BackpackScreen))) {
                    send(new Action(CLOSE, stock.session(), 0, false, ItemStack.EMPTY));
                    return;
                }
                game.setScreen(new BackpackScreen(game.player, stock.session(), BackpackKey::send, stock.kind() == VIEW_SHOW));
            } else if (game.screen instanceof BackpackScreen screen && screen.session() == stock.session()) {
                if (stock.kind() == HIDE) screen.onClose();
                else screen.accept(stock);
            }
        });
    }
}
