package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import com.mojang.logging.LogUtils;
import java.util.Collections;
import java.util.Map;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import io.github.harryhello.creativebackpack.api.BackpackId;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackServer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicLong NEXT_SESSION = new AtomicLong();
    private static final Map<ServerPlayer, Session> SESSIONS = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Predicate<ServerPlayer> connected = player -> false;
    private static volatile BiConsumer<ServerPlayer, Stock> transport = (player, stock) -> {};
    private record Session(BackpackId id, long token, BackpackStorage data, Predicate<ServerPlayer> guard, AbstractContainerMenu menu, boolean panel) {}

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
        return open(player, id, guard, player.containerMenu != player.inventoryMenu);
    }

    public static boolean open(ServerPlayer player, BackpackId id, Predicate<ServerPlayer> guard, boolean panel) {
        var server = player.serverLevel().getServer();
        if (!server.isSameThread()) throw new IllegalStateException("Call on the logical server thread");
        var menu = player.containerMenu;
        if ((!panel && menu != player.inventoryMenu) || !canUse(player, id, guard, menu)) return false;
        var data = BackpackStorage.get(server, id);
        if (data == null) {
            player.displayClientMessage(Component.translatable("creative_backpack.unavailable"), true);
            return false;
        }
        long token = NEXT_SESSION.incrementAndGet();
        var session = new Session(id, token, data, guard, menu, panel);
        SESSIONS.put(player, session);
        transport.accept(player, new Stock(panel ? SHOW_PANEL : SHOW, token, ItemStack.EMPTY,
            Integer.toString(menu.containerId), false));
        if (!panel) {
            data.ledger().snapshot().forEach((key, count) -> {
                if (!key.individual())
                    transport.accept(player, new Stock(STOCK, token, key.stack(1), count.toString(), false));
            });
        }
        return true;
    }

    private static boolean canUse(ServerPlayer player, BackpackId id, Predicate<ServerPlayer> guard,
                                  AbstractContainerMenu menu) {
        if (!player.isAlive() || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
            || player.containerMenu != menu || !ContainerAccess.supports(menu)
            || !menu.stillValid(player) || !connected.test(player)) return false;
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

    /** Called inside the real pickup after vanilla/the loader has granted access. */
    public static boolean tryAutoPickup(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty() || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
            || !player.isAlive() || !BackpackPolicy.allowsAutoPickup(player)) return false;
        var key = new StackKey(stack);
        if (key.individual()) return false;
        var id = BackpackId.personal(player.getUUID());
        var storage = BackpackStorage.existing(player.serverLevel().getServer(), id);
        if (storage == null || !storage.autoPickup() || storage.ledger().count(key).signum() == 0) return false;
        storage.ledger().deposit(key, BigInteger.valueOf(stack.getCount()));
        storage.setDirty();
        stack.setCount(0);
        notifyStock(player, id, storage, key, true, false);
        return true;
    }

    private static void autoPickupSettings(ServerPlayer player, Action action) {
        if (!connected.test(player)) return;
        boolean permitted = BackpackPolicy.allowsAutoPickup(player);
        var server = player.serverLevel().getServer();
        var id = BackpackId.personal(player.getUUID());
        var bag = permitted ? BackpackStorage.existing(server, id) : null;
        if (permitted && action.kind() == SET_AUTO_PICKUP) {
            bag = BackpackStorage.get(server, id);
            if (bag != null) bag.autoPickup(!bag.autoPickup());
            else permitted = false;
        }
        transport.accept(player, new Stock(AUTO_PICKUP_STATE, 0, ItemStack.EMPTY,
            !permitted ? "locked" : bag != null && bag.autoPickup() ? "on" : "off", true));
    }

    /** All actions use the server-authorized session; packets cannot select a shared bag. */
    public static void handle(ServerPlayer player, Action action) {
        if (action.kind() == GET_AUTO_PICKUP || action.kind() == SET_AUTO_PICKUP) {
            autoPickupSettings(player, action);
            return;
        }
        if (action.kind() == OPEN || action.kind() == OPEN_PANEL) {
            if (!BackpackPolicy.allowsDirectAccess()) return;
            boolean panel = action.kind() == OPEN_PANEL;
            if (panel && player.containerMenu.containerId != action.menuId()) return;
            open(player, BackpackId.personal(player.getUUID()), ignored -> BackpackPolicy.allowsDirectAccess(), panel);
            return;
        }
        if (action.kind() == STASH_SLOT) {
            stashSlot(player, action);
            return;
        }
        var session = SESSIONS.get(player);
        if (session == null || session.token() != action.session()) return;
        if (action.kind() == CLOSE) {
            SESSIONS.remove(player);
            return;
        }
        if (!canUse(player, session.id(), session.guard(), session.menu())) {
            revoke(player, session);
            return;
        }
        if (action.kind() == PANEL_PAGE || action.kind() == INDIVIDUAL_PAGE) {
            if ((action.kind() == PANEL_PAGE) == session.panel()) sendPage(player, session, action.slot(), action.query());
            return;
        }
        var menu = session.menu();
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
                    changed = ledger.pickUp(key, key.individual() ? 1 : key.stack(1).getMaxStackSize(), action.rightClick(), n -> {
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
        notifyStock(player, session.id(), data, key, changed, true);
    }

    private static void stashSlot(ServerPlayer player, Action action) {
        var menu = player.containerMenu;
        if (menu.containerId != action.menuId() || action.slot() < 0 || action.slot() >= menu.slots.size()
            || action.stack().isEmpty() || !menu.getCarried().isEmpty()) return;
        var bagSession = SESSIONS.get(player);
        BackpackId id;
        BackpackStorage data;
        if (action.session() != 0) {
            if (bagSession == null || !bagSession.panel() || bagSession.token() != action.session()
                || !canUse(player, bagSession.id(), bagSession.guard(), bagSession.menu())) return;
            id = bagSession.id();
            data = bagSession.data();
        } else {
            // A closed panel never makes a shared bag the implicit destination.
            id = BackpackId.personal(player.getUUID());
            if (!BackpackPolicy.allowsDirectAccess() || !canUse(player, id, ignored -> true, menu)) return;
            data = BackpackStorage.get(player.serverLevel().getServer(), id);
            if (data == null) return;
        }

        var slot = menu.getSlot(action.slot());
        var source = slot.getItem();
        if (source.isEmpty() || source.getCount() != action.stack().getCount()
            || !ItemStack.isSameItemSameComponents(source, action.stack())
            || !ContainerAccess.canStash(player, menu, slot)) return;
        var moved = slot.safeTake(source.getCount(), source.getCount(), player);
        if (moved.isEmpty()) return;
        var key = new StackKey(moved);
        data.ledger().deposit(key, BigInteger.valueOf(moved.getCount()));
        data.setDirty();
        menu.broadcastChanges();
        notifyStock(player, id, data, key, true, false);
    }

    private static void notifyStock(ServerPlayer player, BackpackId id, BackpackStorage data, StackKey key, boolean changed, boolean response) {
        String count = data.ledger().count(key).toString();
        for (var viewer : player.serverLevel().getServer().getPlayerList().getPlayers()) {
            var session = SESSIONS.get(viewer);
            if (session == null || !session.id().equals(id) || (viewer != player && !changed)) continue;
            if (!canUse(viewer, session.id(), session.guard(), session.menu())) {
                revoke(viewer, session);
                continue;
            }
            if (session.panel() || key.individual()) {
                transport.accept(viewer, new Stock(PAGE_CHANGED, session.token(), ItemStack.EMPTY, "", viewer == player && response));
            } else {
                transport.accept(viewer, new Stock(STOCK, session.token(), key.stack(1), count, viewer == player && response));
            }
        }
    }

    private static void sendPage(ServerPlayer player, Session session, int page, String query) {
        int size = session.panel() ? 20 : 45;
        String filter = query.strip().toLowerCase(Locale.ROOT);
        if (page < 0) return;
        BigInteger skip = BigInteger.valueOf((long) page * size);
        int sent = 0;
        boolean more = false;
        transport.accept(player, new Stock(PAGE_START, session.token(), ItemStack.EMPTY, Integer.toString(page), false));
        for (var entry : session.data().ledger().orderedEntries()) {
            var key = entry.getKey();
            if (!session.panel() && !key.individual()) continue;
            if (!filter.isEmpty()) {
                var sample = key.stack(1);
                if (!BuiltInRegistries.ITEM.getKey(sample.getItem()).toString().contains(filter)
                    && !sample.getHoverName().getString().toLowerCase(Locale.ROOT).contains(filter)) continue;
            }
            BigInteger slots = key.individual() ? entry.getValue() : BigInteger.ONE;
            if (skip.compareTo(slots) >= 0) {
                skip = skip.subtract(slots);
                continue;
            }
            slots = slots.subtract(skip);
            skip = BigInteger.ZERO;
            int room = size - sent;
            int rows = slots.min(BigInteger.valueOf(room)).intValueExact();
            for (int row = 0; row < rows; row++) {
                transport.accept(player, new Stock(PAGE_ITEM, session.token(), key.stack(1),
                    key.individual() ? "1" : entry.getValue().toString(), false));
            }
            sent += rows;
            if (slots.compareTo(BigInteger.valueOf(rows)) > 0) {
                more = true;
                break;
            }
        }
        transport.accept(player, new Stock(PAGE_END, session.token(), ItemStack.EMPTY, Integer.toString(page), more));
    }
}
