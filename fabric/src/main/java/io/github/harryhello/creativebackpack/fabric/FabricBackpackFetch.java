package io.github.harryhello.creativebackpack.fabric;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Properties;
import com.mojang.logging.LogUtils;
import io.github.harryhello.creativebackpack.BackpackPackets.Action;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.COMPAT_FETCH;

/** Requests an ordinary inventory transfer; all stock and destination checks happen again on the server. */
public final class FabricBackpackFetch implements ClientModInitializer {
    enum Preference {
        PLACEMENT("enable_placement_backpack_fetch"), RESTOCK("enable_tweakeroo_backpack_restock");
        final String rule;
        Preference(String rule) { this.rule = rule; }
    }

    private record Request(ItemStack stack, String mode, int hotbar, long expires) {}
    private static final EnumMap<Preference, Boolean> VALUES = new EnumMap<>(Preference.class);
    private static Path path;
    private static ClientLevel level;
    private static Request queued;
    private static long nextSend;

    @Override public void onInitializeClient() {
        initialize(FabricLoader.getInstance().getConfigDir());
        FabricBackpackClientRules.register();
        ClientTickEvents.END_CLIENT_TICK.register(FabricBackpackFetch::tick);
    }

    static void initialize(Path config) {
        path = config.resolve("creative-backpack-client.properties");
        if (!Files.exists(path)) return;
        var props = new Properties();
        try (var in = Files.newBufferedReader(path)) {
            props.load(in);
            for (var preference : Preference.values())
                VALUES.put(preference, Boolean.parseBoolean(props.getProperty(preference.rule, "false")));
        } catch (IOException | IllegalArgumentException ex) {
            LogUtils.getLogger().warn("Could not read Creative Backpack client fetch preferences", ex);
        }
    }

    static boolean enabled(Preference preference) { return VALUES.getOrDefault(preference, false); }

    static boolean setEnabled(Preference preference, boolean value) {
        VALUES.put(preference, value);
        if (!value) queued = null;
        var props = new Properties();
        for (var key : Preference.values()) props.setProperty(key.rule, Boolean.toString(enabled(key)));
        try {
            Files.createDirectories(path.getParent());
            try (var out = Files.newBufferedWriter(path)) { props.store(out, "Creative Backpack client preferences"); }
            return true;
        } catch (IOException ex) {
            LogUtils.getLogger().warn("Could not save Creative Backpack client fetch preferences", ex);
            return false;
        }
    }

    public static boolean requestPlacement(ItemStack stack) {
        return stack.getItem() instanceof BlockItem && request(stack, Preference.PLACEMENT, "placement");
    }

    public static boolean requestRestock(ItemStack stack, InteractionHand hand) {
        return request(stack, Preference.RESTOCK, hand == InteractionHand.MAIN_HAND ? "main" : "offhand");
    }

    private static boolean ready(Minecraft game) {
        return game.isSameThread() && game.player != null && game.player.isAlive()
            && game.screen == null && game.gameMode != null && game.level != null
            && game.gameMode.getPlayerMode() == GameType.SURVIVAL
            && game.player.containerMenu == game.player.inventoryMenu
            && game.player.inventoryMenu.getCarried().isEmpty() && ClientPlayNetworking.canSend(Action.TYPE);
    }

    private static boolean request(ItemStack stack, Preference preference, String mode) {
        var game = Minecraft.getInstance();
        if (!enabled(preference) || !ready(game) || stack.isEmpty() || !stack.isStackable()
            || !stack.getComponentsPatch().isEmpty()) return false;
        scope(game);
        var inventory = game.player.getInventory();
        if (inventory.contains(stack) || !destinationEmpty(game, mode)) return false;
        long now = Util.getMillis();
        if (nextSend > now || queued != null && queued.expires >= now) return false;
        // Tick-end runs after the mod's original input handler. Never place or synthesize a click here.
        queued = new Request(stack.copyWithCount(1), mode, inventory.selected, now + 350);
        return true;
    }

    private static void scope(Minecraft game) {
        if (game.level != level) {
            queued = null;
            nextSend = 0;
            level = game.level;
        }
    }

    private static boolean destinationEmpty(Minecraft game, String mode) {
        return switch (mode) {
            case "main" -> game.player.getMainHandItem().isEmpty();
            case "offhand" -> game.player.getOffhandItem().isEmpty();
            default -> game.player.getInventory().getFreeSlot() >= 0;
        };
    }

    static void tick(Minecraft game) {
        scope(game);
        if (queued == null) return;
        long now = Util.getMillis();
        if (queued.expires < now || !ready(game) || game.player.getInventory().selected != queued.hotbar
            || game.player.getInventory().contains(queued.stack) || !destinationEmpty(game, queued.mode)) {
            queued = null;
            return;
        }
        if (nextSend > now) return;
        var request = queued;
        queued = null;
        nextSend = now + 350;
        ClientPlayNetworking.send(new Action(COMPAT_FETCH, 0, game.player.inventoryMenu.containerId,
            request.hotbar, false, request.stack, request.mode));
    }
}
