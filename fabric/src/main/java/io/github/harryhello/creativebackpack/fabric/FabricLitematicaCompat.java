package io.github.harryhello.creativebackpack.fabric;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import com.mojang.logging.LogUtils;
import io.github.harryhello.creativebackpack.BackpackPackets.Action;
import io.github.harryhello.creativebackpack.BackpackPackets.Stock;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

/** Asynchronous, default-off material-list availability. Never touches Litematica's inventory or placement. */
public final class FabricLitematicaCompat implements ClientModInitializer {
    private static final int MAX_IDS = 32;
    private static final int MAX_OBSERVED = 2048;
    private static final long REFRESH_MS = 5000;
    private static final long EXPIRY_MS = 20000;
    private static final String SCREEN = "fi.dy.masa.litematica.gui.GuiMaterialList";
    private static final LinkedHashMap<String, Observation> OBSERVED = new LinkedHashMap<>(64, 0.75f, true);
    private static Path preference;
    private static boolean enabled;
    private static boolean refreshErrorLogged;
    private static ClientPacketListener connection;
    private static ClientLevel level;
    private static long requestCounter, nextRequest;
    private static Pending pending;

    private static final class Observation {
        long lastSeen, expires;
        int count;
    }

    private record Pending(long id, long expires, Set<String> ids) {}

    @Override public void onInitializeClient() {
        if (!FabricLoader.getInstance().isModLoaded("litematica")) return;
        preference = FabricLoader.getInstance().getConfigDir().resolve("creative-backpack-litematica.txt");
        try {
            enabled = Files.exists(preference) && Files.size(preference) <= 16
                && Files.readString(preference).strip().equals("on");
        } catch (IOException ex) {
            LogUtils.getLogger().warn("Could not read the Creative Backpack Litematica preference", ex);
        }
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            ClientCommandManager.literal("creativebackpack_litematica")
                .executes(ctx -> status(ctx.getSource()))
                .then(ClientCommandManager.literal("on").executes(ctx -> set(ctx.getSource(), true)))
                .then(ClientCommandManager.literal("off").executes(ctx -> set(ctx.getSource(), false)))
                .then(ClientCommandManager.literal("status").executes(ctx -> status(ctx.getSource())))));
        ClientTickEvents.END_CLIENT_TICK.register(FabricLitematicaCompat::tick);
    }

    private static int status(FabricClientCommandSource source) {
        source.sendFeedback(enabled
            ? Component.translatableWithFallback("creative_backpack.compat.litematica.on",
                "Litematica availability includes personal backpack stock. Withdraw it manually before building.")
            : Component.translatableWithFallback("creative_backpack.compat.litematica.off",
                "Litematica availability uses carried inventory only."));
        return 1;
    }

    private static int set(FabricClientCommandSource source, boolean value) {
        enabled = value;
        reset();
        try {
            Files.createDirectories(preference.getParent());
            Files.writeString(preference, value ? "on\n" : "off\n");
        } catch (IOException ex) {
            LogUtils.getLogger().warn("Could not save the Creative Backpack Litematica preference", ex);
            source.sendError(Component.translatableWithFallback("creative_backpack.compat.litematica.unsaved",
                "Changed for this session only; could not save the Litematica preference."));
        }
        refreshCurrentList(Minecraft.getInstance());
        return status(source);
    }

    private static boolean active(Minecraft game) {
        return enabled && game.player != null && game.gameMode != null && game.level != null
            && game.gameMode.getPlayerMode() == GameType.SURVIVAL && ClientPlayNetworking.canSend(Action.TYPE);
    }

    private static void reset() {
        OBSERVED.clear();
        pending = null;
        nextRequest = 0;
    }

    private static boolean updateScope(Minecraft game) {
        if (connection != game.getConnection() || level != game.level) {
            reset();
            connection = game.getConnection();
            level = game.level;
        }
        if (active(game)) return true;
        if (!OBSERVED.isEmpty() || pending != null) reset();
        return false;
    }

    /** Called from the material entry getter on the client thread; no packet or disk work here. */
    public static int withPersonalStock(ItemStack stack, int inventoryCount) {
        var game = Minecraft.getInstance();
        if (!enabled || !game.isSameThread() || !active(game) || connection != game.getConnection()
            || level != game.level || stack.isEmpty() || !stack.getComponentsPatch().isEmpty()) return inventoryCount;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (id.length() > MAX_QUERY_CHARS) return inventoryCount;
        var observation = OBSERVED.computeIfAbsent(id, ignored -> new Observation());
        observation.lastSeen = Util.getMillis();
        while (OBSERVED.size() > MAX_OBSERVED) OBSERVED.pollFirstEntry();
        return (int) Math.min(Integer.MAX_VALUE, (long) inventoryCount + observation.count);
    }

    private static void tick(Minecraft game) {
        if (!updateScope(game)) return;
        long now = Util.getMillis();
        boolean changed = false;
        var iterator = OBSERVED.values().iterator();
        while (iterator.hasNext()) {
            var observation = iterator.next();
            if (observation.expires > 0 && observation.expires <= now) {
                changed |= observation.count > 0;
                observation.count = 0;
                observation.expires = 0;
            }
            if (observation.lastSeen + EXPIRY_MS < now) iterator.remove();
        }
        if (changed) refreshCurrentList(game);
        if (pending != null && pending.expires() <= now) pending = null;
        if (pending != null || nextRequest > now) return;
        var ids = new LinkedHashSet<String>();
        var query = new StringBuilder();
        for (var row : OBSERVED.entrySet()) {
            var observation = row.getValue();
            if (observation.lastSeen + REFRESH_MS < now || observation.expires > now + 2000) continue;
            String id = row.getKey();
            if (query.length() + id.length() + 1 > MAX_QUERY_CHARS) continue;
            if (!ids.isEmpty()) query.append('\n');
            query.append(id);
            ids.add(id);
            if (ids.size() == MAX_IDS) break;
        }
        if (ids.isEmpty()) return;
        if (requestCounter == Long.MAX_VALUE) requestCounter = 0;
        long ticket = ++requestCounter;
        pending = new Pending(ticket, now + 2200, ids);
        nextRequest = now + 300;
        ClientPlayNetworking.send(new Action(LITEMATICA_COUNTS, ticket, -1, 0, false, ItemStack.EMPTY, query.toString()));
    }

    public static boolean accept(Stock response) {
        if (response.kind() != LITEMATICA_COUNTS_REPLY) return false;
        var game = Minecraft.getInstance();
        game.execute(() -> receive(game, response));
        return true;
    }

    private static void receive(Minecraft game, Stock response) {
        if (!updateScope(game) || pending == null || response.session() != pending.id()
            || pending.expires() < Util.getMillis()) return;
        var ids = pending.ids();
        pending = null;
        long expiry = Util.getMillis() + REFRESH_MS;
        var amounts = new LinkedHashMap<String, Integer>();
        if (response.response()) {
            for (var line : response.count().split("\n", MAX_IDS + 1)) {
                int delimiter = line.indexOf('=');
                if (delimiter < 0) continue;
                var id = line.substring(0, delimiter);
                if (!ids.contains(id)) continue;
                try { amounts.put(id, Math.max(0, Integer.parseInt(line.substring(delimiter + 1)))); }
                catch (NumberFormatException ignored) {}
            }
        } else {
            // A server or pack disabled access; stop showing cached stock immediately.
            ids = Set.copyOf(OBSERVED.keySet());
            nextRequest = Util.getMillis() + REFRESH_MS;
        }
        boolean changed = false;
        for (var id : ids) {
            var observation = OBSERVED.get(id);
            if (observation == null) continue;
            int count = amounts.getOrDefault(id, 0);
            changed |= observation.count != count;
            observation.count = count;
            observation.expires = expiry;
        }
        if (changed) refreshCurrentList(game);
    }

    // getCountAvailable() is live, but Litematica caches missing-only filtering and sort order.
    private static void refreshCurrentList(Minecraft game) {
        if (game.screen == null || !game.screen.getClass().getName().equals(SCREEN)) return;
        try {
            var method = game.screen.getClass().getSuperclass().getDeclaredMethod("getListWidget");
            if (!method.trySetAccessible()) return;
            var list = method.invoke(game.screen);
            if (list != null) list.getClass().getMethod("refreshEntries").invoke(list);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            if (!refreshErrorLogged) {
                refreshErrorLogged = true;
                LogUtils.getLogger().warn("Litematica list refresh is unavailable; use its Refresh button after counts change", ex);
            }
        }
    }
}
