package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import com.mojang.logging.LogUtils;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import io.github.harryhello.creativebackpack.api.BackpackId;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackServer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicLong NEXT_SESSION = new AtomicLong();
    private static final Map<ServerPlayer, Session> SESSIONS = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Predicate<ServerPlayer> connected = player -> false;
    private static volatile BiConsumer<ServerPlayer, Stock> transport = (player, stock) -> {};
    private record Session(BackpackId id, long token, BackpackStorage data, Predicate<ServerPlayer> guard) {}

    private BackpackServer() {}

    /** Loader wiring, not an add-on API. */
    public static void bindTransport(Predicate<ServerPlayer> available, BiConsumer<ServerPlayer, Stock> send) {
        connected = available;
        transport = send;
    }

    public static BackpackId createShared(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Call on the logical server thread");
        return BackpackStorage.createShared(server);
    }

    public static boolean open(ServerPlayer player, BackpackId id, Predicate<ServerPlayer> guard) {
        var server = player.serverLevel().getServer();
        if (!server.isSameThread()) throw new IllegalStateException("Call on the logical server thread");
        if (!canUse(player, id, guard)) return false;
        var data = BackpackStorage.get(server, id);
        if (data == null) {
            player.displayClientMessage(Component.translatable("creative_backpack.unavailable"), true);
            return false;
        }
        long token = NEXT_SESSION.incrementAndGet();
        SESSIONS.put(player, new Session(id, token, data, guard));
        transport.accept(player, signal(SHOW, token));
        data.ledger().snapshot().forEach((key, count) ->
            transport.accept(player, new Stock(STOCK, token, key.stack(1), count.toString(), false)));
        return true;
    }

    private static boolean canUse(ServerPlayer player, BackpackId id, Predicate<ServerPlayer> guard) {
        if (!player.isAlive() || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
            || player.containerMenu != player.inventoryMenu || !connected.test(player)) return false;
        if (id.kind() == BackpackId.Kind.PERSONAL && !id.uuid().equals(player.getUUID())) return false;
        try {
            return guard.test(player);
        } catch (RuntimeException ex) {
            LOGGER.warn("Creative Backpack add-on denied access after its guard failed", ex);
            return false;
        }
    }

    private static Stock signal(int kind, long token) {
        return new Stock(kind, token, ItemStack.EMPTY, "", false);
    }

    private static void revoke(ServerPlayer player, Session session) {
        SESSIONS.remove(player);
        if (connected.test(player)) transport.accept(player, signal(HIDE, session.token()));
    }

    /** All actions use the server-authorized session; packets cannot select a shared bag. */
    public static void handle(ServerPlayer player, Action action) {
        if (action.kind() == OPEN) {
            open(player, BackpackId.personal(player.getUUID()), ignored -> true);
            return;
        }
        var session = SESSIONS.get(player);
        if (session == null || session.token() != action.session()) return;
        if (action.kind() == CLOSE) {
            SESSIONS.remove(player);
            return;
        }
        if (!canUse(player, session.id(), session.guard())) {
            revoke(player, session);
            return;
        }
        var menu = player.inventoryMenu;
        var data = session.data();
        var ledger = data.ledger();
        if (action.stack().isEmpty()) return;
        var key = new StackKey(action.stack());
        var inventory = player.getInventory();
        var cursor = menu.getCarried();
        boolean changed = false;
        switch (action.kind()) {
            case DEPOSIT_HOTBAR -> {
                var source = cursor.isEmpty() && action.slot() >= 0 && action.slot() < 9
                    ? inventory.getItem(action.slot()) : ItemStack.EMPTY;
                if (!source.isEmpty() && key.equals(new StackKey(source))) {
                    var taken = inventory.removeItem(action.slot(), action.rightClick() ? 1 : source.getCount());
                    if (!taken.isEmpty()) {
                        ledger.deposit(key, BigInteger.valueOf(taken.getCount()));
                        inventory.setChanged();
                        changed = true;
                    }
                }
            }
            case DEPOSIT_CURSOR -> {
                if (!cursor.isEmpty() && key.equals(new StackKey(cursor))) {
                    int n = action.rightClick() ? 1 : cursor.getCount();
                    ledger.deposit(key, BigInteger.valueOf(n));
                    menu.setCarried(cursor.copyWithCount(cursor.getCount() - n));
                    changed = true;
                }
            }
            case PICK_UP -> {
                if (cursor.isEmpty()) {
                    changed = ledger.pickUp(key, key.stack(1).getMaxStackSize(), action.rightClick(), n -> {
                        menu.setCarried(key.stack(n));
                        return n;
                    }) != 0;
                }
            }
            default -> { return; }
        }
        if (changed) {
            data.setDirty();
            // Uses vanilla carried-item and slot synchronization, including menu close handling.
            menu.broadcastChanges();
        }
        String count = ledger.count(key).toString();
        transport.accept(player, new Stock(STOCK, session.token(), key.stack(1), count, true));
        if (changed) {
            // Other authorized viewers see the same stock; the client never chooses the ID.
            for (var viewer : player.serverLevel().getServer().getPlayerList().getPlayers()) {
                if (viewer == player) continue;
                var watching = SESSIONS.get(viewer);
                if (watching == null || !watching.id().equals(session.id())) continue;
                if (canUse(viewer, watching.id(), watching.guard())) {
                    transport.accept(viewer, new Stock(STOCK, watching.token(), key.stack(1), count, false));
                } else revoke(viewer, watching);
            }
        }
    }
}
