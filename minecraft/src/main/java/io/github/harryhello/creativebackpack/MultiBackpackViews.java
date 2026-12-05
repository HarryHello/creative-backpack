package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import io.github.harryhello.creativebackpack.api.BackpackId;
import io.github.harryhello.creativebackpack.api.BackpackView;
import io.github.harryhello.creativebackpack.api.BackpackView.Permission;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.AbstractContainerMenu;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

/** Logical-server-only projections. Only snapshots of explicitly visible sources are sent. */
final class MultiBackpackViews {
    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();
    record Visible(int index, BackpackId id, BackpackStorage bag, String name, Permission permission) {}

    private static final class Session {
        final BackpackView view;
        final Predicate<ServerPlayer> entry;
        final AbstractContainerMenu menu;
        final long token;
        List<Visible> sources = List.of();
        int destination = -1;
        int lastLookupTick = Integer.MIN_VALUE;
        Session(BackpackView view, Predicate<ServerPlayer> entry, AbstractContainerMenu menu, long token) {
            this.view = view; this.entry = entry; this.menu = menu; this.token = token;
        }
    }

    private MultiBackpackViews() {}

    static boolean active(ServerPlayer player) { return SESSIONS.containsKey(player); }
    static boolean hasSessions() { return !SESSIONS.isEmpty(); }
    static void forget(ServerPlayer player) { SESSIONS.remove(player); }

    static boolean open(ServerPlayer player, BackpackView view, Predicate<ServerPlayer> entry) {
        var server = player.serverLevel().getServer();
        if (!server.isSameThread()) throw new IllegalStateException("Call on the logical server thread");
        var menu = player.containerMenu;
        if (menu != player.inventoryMenu || !BackpackServer.viewEntryValid(player, entry, menu)) return false;
        var session = new Session(view, entry, menu, BackpackServer.nextToken());
        session.sources = visible(player, view, true);
        if (session.sources.isEmpty()) return false;
        if (view.defaultDeposit() == null) {
            session.destination = session.sources.stream().filter(x -> x.permission().insert())
                .mapToInt(Visible::index).findFirst().orElse(-1);
        } else {
            session.destination = session.sources.stream().filter(x -> x.id().equals(view.defaultDeposit()) && x.permission().insert())
                .mapToInt(Visible::index).findFirst().orElse(-1);
        }
        BackpackServer.forgetSingle(player);
        SESSIONS.put(player, session);
        send(player, session, VIEW_SHOW, ItemStack.EMPTY, "", false);
        snapshot(player, session);
        return true;
    }

    private static List<Visible> visible(ServerPlayer player, BackpackView view, boolean createPersonal) {
        var sources = new ArrayList<Visible>();
        var server = player.serverLevel().getServer();
        for (int i = 0; i < view.sources().size(); i++) {
            var source = view.sources().get(i);
            var id = source.id();
            boolean personal = id.kind() == BackpackId.Kind.PERSONAL;
            if (personal && !id.uuid().equals(player.getUUID())) continue;
            var permission = BackpackServer.viewPermission(player, source);
            if (!permission.visible()) continue;
            if (player.isSpectator()) permission = BackpackView.Permission.READ_ONLY;
            var bag = personal && createPersonal ? BackpackStorage.get(server, id) : BackpackStorage.existing(server, id);
            if (bag == null) continue;
            var name = source.alias().isEmpty() ? bag.displayName() : source.alias();
            sources.add(new Visible(i, id, bag, name, permission));
        }
        return List.copyOf(sources);
    }

    private static boolean refresh(ServerPlayer player, Session session) {
        if (!BackpackServer.viewEntryValid(player, session.entry, session.menu)) {
            hide(player, session);
            return false;
        }
        var sources = visible(player, session.view, false);
        if (sources.isEmpty()) {
            hide(player, session);
            return false;
        }
        if (!session.sources.equals(sources)) {
            session.sources = sources;
            // Never silently switch a deposit to a different bag when permissions change.
            if (depositSource(session) == null) session.destination = -1;
            snapshot(player, session);
        }
        return true;
    }

    private static void hide(ServerPlayer player, Session session) {
        SESSIONS.remove(player);
        send(player, session, HIDE, ItemStack.EMPTY, "", false);
    }

    private static Visible depositSource(Session session) {
        for (var s : session.sources)
            if (s.index() == session.destination && s.permission().insert()) return s;
        return null;
    }

    private static void snapshot(ServerPlayer player, Session session) {
        send(player, session, VIEW_RESET, ItemStack.EMPTY, "", false);
        for (var s : session.sources) {
            String labelType = !s.name().isEmpty() ? "n" : s.id().kind() == BackpackId.Kind.PERSONAL ? "p" : "s";
            String flags = (s.permission().extract() ? "1" : "0") + (s.permission().insert() ? "1" : "0");
            send(player, session, VIEW_SOURCE, ItemStack.EMPTY,
                s.index() + "\n" + flags + "\n" + labelType + "\n" + s.name(), false);
        }
        var grouped = aggregate(session.sources, false);
        for (var source : session.sources)
            CatalogStock.maxBooks(player.registryAccess(), source.bag(),
                (key, count) -> grouped.merge(key, count, BigInteger::add));
        grouped.forEach((key, count) ->
            send(player, session, STOCK, key.stack(1), count.toString(), false));
        send(player, session, VIEW_END, ItemStack.EMPTY, Integer.toString(session.destination), false);
        send(player, session, PAGE_CHANGED, ItemStack.EMPTY, "", false);
        BackpackDebtPolicy.send(player, session.token);
    }

    static void refreshDebt(ServerPlayer player) {
        var session = SESSIONS.get(player);
        if (session != null && refresh(player, session)) BackpackDebtPolicy.send(player, session.token);
    }

    static Map<StackKey, BigInteger> aggregate(List<Visible> sources, boolean independent) {
        var counts = new LinkedHashMap<StackKey, BigInteger>();
        for (var source : sources) for (var entry : source.bag().ledger(independent).orderedEntries()) {
            if (entry.getKey().individual() == independent)
                counts.merge(entry.getKey(), entry.getValue(), BigInteger::add);
        }
        return counts;
    }

    private static BigInteger total(Session session, StackKey key) {
        var n = BigInteger.ZERO;
        for (var s : session.sources) n = n.add(s.bag().count(key));
        return n;
    }

    /** Plan against live balances, then apply without callbacks between ledgers. */
    static Map<Visible, Integer> planWithdrawal(List<Visible> sources, StackKey key, int wanted) {
        var plan = new LinkedHashMap<Visible, Integer>();
        for (var source : sources) {
            if (wanted == 0) break;
            if (!source.permission().extract()) continue;
            int n = source.bag().count(key).min(BigInteger.valueOf(wanted)).intValueExact();
            if (n > 0) {
                plan.put(source, n);
                wanted -= n;
            }
        }
        return plan;
    }

    static boolean handle(ServerPlayer player, Action action) {
        var session = SESSIONS.get(player);
        if (session == null || session.token != action.session()) return false;
        if (action.kind() == CLOSE) {
            forget(player);
            return true;
        }
        if (!refresh(player, session)) return true;
        switch (action.kind()) {
            case VIEW_POLL -> {}
            case VIEW_SELECT -> {
                for (var s : session.sources) {
                    if (s.index() == action.slot() && s.permission().insert()) {
                        session.destination = s.index();
                        break;
                    }
                }
                send(player, session, VIEW_END, ItemStack.EMPTY, Integer.toString(session.destination), true);
            }
            case VIEW_LOOKUP -> details(player, session, action.stack());
            case INDIVIDUAL_PAGE -> page(player, session, action.slot(), action.menuId(), action.query(), action.rightClick());
            case DEPOSIT_CURSOR, DEPOSIT_HOTBAR, PICK_UP -> {
                if (!player.isSpectator()) mutate(player, session, action);
            }
            case STASH_SLOT -> {
                if (player.isSpectator()) return true;
                var destination = depositSource(session);
                if (destination != null) {
                    var key = BackpackSlotStash.move(player, session.menu, action, destination.bag());
                    if (key != null) {
                        var server = player.serverLevel().getServer();
                        stockChanged(server, Set.of(destination.id()), Set.of(key));
                        BackpackServer.singleStockChanged(player, destination.id(), destination.bag(), key);
                    }
                }
            }
            case FILL_SLOT -> { if (!player.isSpectator()) fillSlot(player, session, action); }
            case SCROLL_TRANSFER, SCROLL_MATCHING -> {
                if (!player.isSpectator()) scrollTransfer(player, session, action);
            }
            default -> {}
        }
        return true;
    }

    private static void details(ServerPlayer player, Session session, ItemStack item) {
        if (item.isEmpty()) return;
        int tick = player.serverLevel().getServer().getTickCount();
        if (session.lastLookupTick == tick) return;
        session.lastLookupTick = tick;
        var key = new StackKey(item);
        var out = new StringBuilder();
        for (var s : session.sources) {
            var count = s.bag().count(key);
            if (count.signum() > 0) out.append(s.index()).append(':').append(count).append(';');
        }
        send(player, session, VIEW_DETAIL, key.stack(1), out.toString(), false);
    }

    private static void scrollTransfer(ServerPlayer player, Session session, Action action) {
        if (!BackpackScrollTransfer.allowed(player, session.menu, action)) return;
        var key = new StackKey(action.stack());
        if (!action.rightClick() && BackpackDebtPolicy.blocks(player, key)) return;
        var changed = new java.util.LinkedHashSet<Visible>();
        boolean matching = action.kind() == SCROLL_MATCHING;
        var slots = matching ? BackpackMatchingTransfer.slots(player, session.menu, action.slot(), key)
            : java.util.List.<net.minecraft.world.inventory.Slot>of();
        if (action.rightClick()) {
            var dest = depositSource(session);
            if (dest != null && (matching ? BackpackMatchingTransfer.deposit(slots, key, dest.bag())
                : BackpackScrollTransfer.deposit(player, session.menu, action.slot(), key, dest.bag())))
                changed.add(dest);
        } else if (matching || action.slot() == -1) {
            int capacity = matching ? BackpackMatchingTransfer.capacity(slots, key) : BackpackScrollTransfer.limit(key);
            if (capacity <= 0) return;
            var plan = planWithdrawal(session.sources, key, capacity);
            if (plan.isEmpty()) return;
            for (var source : plan.keySet()) source.bag().ledger(key);
            int offered = plan.values().stream().mapToInt(Integer::intValue).sum();
            int remaining = matching ? BackpackMatchingTransfer.insert(slots, key, offered)
                : BackpackScrollTransfer.putInInventory(player, key, offered);
            for (var entry : plan.entrySet()) {
                int used = Math.min(remaining, entry.getValue());
                if (used == 0) break;
                var source = entry.getKey();
                source.bag().applyDeltas(Map.of(key, BigInteger.valueOf(-used)));
                remaining -= used;
                changed.add(source);
            }
        }
        if (!changed.isEmpty()) {
            session.menu.broadcastChanges();
            for (var source : changed) BackpackServer.singleStockChanged(player, source.id(), source.bag(), key);
            stockChanged(player.serverLevel().getServer(),
                changed.stream().map(Visible::id).collect(java.util.stream.Collectors.toSet()), Set.of(key));
        }
    }

    private static void fillSlot(ServerPlayer player, Session session, Action action) {
        if (action.stack().isEmpty()) return;
        var key = new StackKey(action.stack());
        if (BackpackDebtPolicy.blocks(player, key)) return;
        var fill = BackpackGestures.prepareFill(player, session.menu, action, key);
        if (fill == null) return;
        var plan = planWithdrawal(session.sources, key, fill.capacity());
        if (plan.isEmpty()) return;
        for (var source : plan.keySet()) source.bag().ledger(key);
        int amount = 0;
        for (var entry : plan.entrySet()) {
            entry.getKey().bag().applyDeltas(Map.of(key, BigInteger.valueOf(-entry.getValue())));
            amount += entry.getValue();
        }
        fill.apply(key, amount);
        session.menu.broadcastChanges();
        for (var source : plan.keySet()) BackpackServer.singleStockChanged(player, source.id(), source.bag(), key);
        stockChanged(player.serverLevel().getServer(), plan.keySet().stream().map(Visible::id)
            .collect(java.util.stream.Collectors.toSet()), Set.of(key));
    }

    private static void mutate(ServerPlayer player, Session session, Action action) {
        if (action.stack().isEmpty()) return;
        var key = new StackKey(action.stack());
        var cursor = session.menu.getCarried();
        var changed = new ArrayList<Visible>();
        if (action.kind() == PICK_UP && cursor.isEmpty() && !BackpackDebtPolicy.blocks(player, key)) {
            int wanted = action.rightClick() || key.individual() ? 1 : key.stack(1).getMaxStackSize();
            var plan = planWithdrawal(session.sources, key, wanted);
            // Loading a previously untouched table can fail; perform all reads before debiting any source.
            for (var source : plan.keySet()) source.bag().ledger(key);
            int amount = 0;
            for (var entry : plan.entrySet()) {
                var source = entry.getKey();
                source.bag().applyDeltas(Map.of(key, BigInteger.valueOf(-entry.getValue())));
                amount += entry.getValue();
                changed.add(source);
            }
            if (amount > 0) session.menu.setCarried(key.stack(amount));
        } else if (action.kind() != PICK_UP) {
            var dest = depositSource(session);
            var inventory = player.getInventory();
            boolean fromCursor = action.kind() == DEPOSIT_CURSOR;
            var stack = fromCursor ? cursor : cursor.isEmpty() && action.slot() >= 0 && action.slot() < 9
                ? inventory.getItem(action.slot()) : ItemStack.EMPTY;
            if (dest != null && !stack.isEmpty() && key.equals(new StackKey(stack))) {
                int n = action.rightClick() ? 1 : stack.getCount();
                var ledger = dest.bag().ledger(key);
                if (fromCursor) session.menu.setCarried(stack.copyWithCount(stack.getCount() - n));
                else {
                    inventory.removeItem(action.slot(), n);
                    inventory.setChanged();
                }
                ledger.deposit(key, BigInteger.valueOf(n));
                changed.add(dest);
            }
        }
        if (!changed.isEmpty()) {
            session.menu.broadcastChanges();
            for (var s : changed) BackpackServer.singleStockChanged(player, s.id(), s.bag(), key);
            stockChanged(player.serverLevel().getServer(), changed.stream().map(Visible::id)
                .collect(java.util.stream.Collectors.toSet()), Set.of(key));
        }
        send(player, session, VIEW_ACK, key.stack(1), "", false);
    }

    static void stockChanged(MinecraftServer server, Set<BackpackId> ids, Set<StackKey> keys) {
        for (var viewer : server.getPlayerList().getPlayers()) {
            var session = SESSIONS.get(viewer);
            if (session == null || session.view.sources().stream().noneMatch(s -> ids.contains(s.id()))) continue;
            if (!refresh(viewer, session)) continue;
            if (session.sources.stream().noneMatch(s -> ids.contains(s.id()))) continue;
            boolean gear = false;
            for (var key : keys) {
                if (!CatalogStock.grouped(key)) gear = true;
                else send(viewer, session, STOCK, key.stack(1), total(session, key).toString(), false);
            }
            if (gear) send(viewer, session, PAGE_CHANGED, ItemStack.EMPTY, "", false);
        }
    }

    private static void page(ServerPlayer player, Session session, int page, int ticket, String query, boolean sort) {
        if (page < 0 || ticket <= 0 || (long) page * 45 >= Integer.MAX_VALUE) return;
        Iterable<Map.Entry<StackKey, BigInteger>> entries = () -> session.sources.stream()
            .flatMap(source -> java.util.stream.StreamSupport.stream(source.bag().independentEntries().spliterator(), false))
            .iterator();
        String reply = Integer.toString(ticket);
        send(player, session, PAGE_START, ItemStack.EMPTY, reply, false);
        if (!IndependentCatalogPager.allowRequest(player)) {
            send(player, session, PAGE_END, ItemStack.EMPTY, reply + ":-2", false);
            return;
        }
        var ordered = sort ? IndependentSortSnapshot.get(player, session.token, session.sources.stream().map(Visible::bag).toList(), entries) : null;
        boolean fallback = sort && ordered == null;
        var window = IndependentCatalogPager.read(ordered == null ? entries : ordered, page, query);
        for (var stack : window.items()) send(player, session, PAGE_ITEM, stack, "1", false);
        send(player, session, PAGE_END, ItemStack.EMPTY, reply + ":" + window.exactSize() + (fallback ? ":limit" : ""), window.exactSize() < 0);
    }

    private static void send(ServerPlayer player, Session session, int kind, ItemStack item, String data, boolean flag) {
        BackpackServer.sendView(player, new Stock(kind, session.token, item, data, flag));
    }
}
