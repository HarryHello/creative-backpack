package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import com.mojang.logging.LogUtils;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import io.github.harryhello.creativebackpack.api.BackpackId;
import io.github.harryhello.creativebackpack.api.BackpackTransfer;
import io.github.harryhello.creativebackpack.api.BackpackView;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import org.slf4j.Logger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.RecipeBookMenu;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackServer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicLong NEXT_SESSION = new AtomicLong();
    private static final Map<ServerPlayer, Session> SESSIONS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerPlayer, RecipeHint> RECIPE_HINTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerPlayer, Integer> NEXT_COMPAT_FETCH = Collections.synchronizedMap(new WeakHashMap<>());
    private record RecipeHint(java.lang.ref.WeakReference<RecipeBookMenu<?, ?>> menu, BackpackId id) {}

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

    public static boolean openView(ServerPlayer player, BackpackView view, Predicate<ServerPlayer> entry) {
        return MultiBackpackViews.open(player, view, entry);
    }

    public static boolean renameShared(MinecraftServer server, BackpackId id, String name, BooleanSupplier admin) {
        if (!server.isSameThread()) throw new IllegalStateException("Call on the logical server thread");
        if (id.kind() != BackpackId.Kind.SHARED || !allowsTransfer(admin)) return false;
        var bag = BackpackStorage.existing(server, id);
        if (bag == null) return false;
        bag.displayName(name);
        MultiBackpackViews.stockChanged(server, Set.of(id), Set.of());
        return true;
    }

    public static BackpackView.Permission storedPermission(ServerPlayer player, BackpackId id) {
        var server = player.serverLevel().getServer();
        if (!server.isSameThread()) throw new IllegalStateException("Call on the logical server thread");
        if (id.kind() == BackpackId.Kind.PERSONAL)
            return id.uuid().equals(player.getUUID()) ? BackpackView.Permission.READ_WRITE : BackpackView.Permission.HIDDEN;
        var bag = BackpackStorage.existing(server, id);
        return bag == null ? BackpackView.Permission.HIDDEN : bag.permission(player.getUUID());
    }

    static void adminChanged(MinecraftServer server, BackpackId id, BackpackStorage data, StackKey key) {
        var keys = key == null ? Set.<StackKey>of() : Set.of(key);
        MultiBackpackViews.stockChanged(server, Set.of(id), keys);
        for (var viewer : server.getPlayerList().getPlayers()) {
            var session = SESSIONS.get(viewer);
            if (session == null || !session.id().equals(id)) continue;
            if (data.deleted() || !canUse(viewer, id, session.guard(), session.menu())) {
                revoke(viewer, session);
            } else if (key != null) {
                if (!CatalogStock.grouped(key)) transport.accept(viewer, signal(PAGE_CHANGED, session.token()));
                else transport.accept(viewer, new Stock(STOCK, session.token(), key.stack(1), data.count(key).toString(), false));
            }
        }
    }

    static long nextToken() { return NEXT_SESSION.incrementAndGet(); }
    static void forgetSingle(ServerPlayer player) { SESSIONS.remove(player); }
    static void sendView(ServerPlayer player, Stock message) { transport.accept(player, message); }

    static boolean viewEntryValid(ServerPlayer player, Predicate<ServerPlayer> guard, AbstractContainerMenu menu) {
        return canUse(player, BackpackId.personal(player.getUUID()), guard, menu);
    }

    static BackpackView.Permission viewPermission(ServerPlayer player, BackpackView.Source source) {
        try {
            var result = source.permission().apply(player);
            return result == null ? BackpackView.Permission.HIDDEN : result;
        } catch (RuntimeException ex) {
            LOGGER.warn("Creative Backpack add-on denied a view source after its guard failed", ex);
            return BackpackView.Permission.HIDDEN;
        }
    }

    /** Implementation of BackpackAccess.beginTransfer. */
    public static Optional<BackpackTransfer> beginTransfer(MinecraftServer server, BackpackId id,
                                                           BooleanSupplier guard) {
        if (!server.isSameThread()) throw new IllegalStateException("Call on the logical server thread");
        if (id.kind() != BackpackId.Kind.SHARED || !allowsTransfer(guard)) return Optional.empty();
        var bag = BackpackStorage.existing(server, id);
        if (bag == null) return Optional.empty();
        int tick = server.getTickCount();
        return Optional.of(new PendingBackpackTransfer(bag, server::isSameThread,
            () -> server.getTickCount() == tick && !bag.deleted() && allowsTransfer(guard),
            keys -> queueAutomationUpdate(server, id, bag, keys)));
    }

    private static boolean allowsTransfer(BooleanSupplier guard) {
        try {
            return guard.getAsBoolean();
        } catch (RuntimeException ex) {
            LOGGER.warn("Creative Backpack add-on denied a transfer after its guard failed", ex);
            return false;
        }
    }

    private static void queueAutomationUpdate(MinecraftServer server, BackpackId id, BackpackStorage bag,
                                              Set<StackKey> keys) {
        if ((SESSIONS.isEmpty() && !MultiBackpackViews.hasSessions()) || !bag.queueStockUpdates(keys)) return;
        // No network or add-on callbacks while the caller is still applying its own half of the transfer.
        server.tell(new TickTask(server.getTickCount(), () -> {
            var updates = bag.drainStockUpdates();
            MultiBackpackViews.stockChanged(server, Set.of(id), updates);
            for (var viewer : server.getPlayerList().getPlayers()) {
                var session = SESSIONS.get(viewer);
                if (session == null || !session.id().equals(id)) continue;
                if (bag.deleted() || !canUse(viewer, id, session.guard(), session.menu())) {
                    revoke(viewer, session);
                    continue;
                }
                boolean pageChanged = false;
                for (var key : updates) {
                    if (!CatalogStock.grouped(key)) pageChanged = true;
                    else transport.accept(viewer, new Stock(STOCK, session.token(), key.stack(1),
                        bag.count(key).toString(), false));
                }
                if (pageChanged)
                    transport.accept(viewer, signal(PAGE_CHANGED, session.token()));
            }
        }));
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
        MultiBackpackViews.forget(player);
        long token = nextToken();
        var session = new Session(id, token, data, guard, menu, panel);
        SESSIONS.put(player, session);
        transport.accept(player, new Stock(panel ? SHOW_PANEL : SHOW, token, ItemStack.EMPTY,
            Integer.toString(menu.containerId), false));
        data.ledger().snapshot().forEach((key, count) ->
            transport.accept(player, new Stock(STOCK, token, key.stack(1), count.toString(), false)));
        CatalogStock.maxBooks(player.registryAccess(), data, (key, count) ->
            transport.accept(player, new Stock(STOCK, token, key.stack(1), count.toString(), false)));
        BackpackDebtPolicy.send(player, token);
        return true;
    }

    static void refreshDebt(ServerPlayer player) {
        var session = SESSIONS.get(player);
        if (session != null && !session.data().deleted() && canUse(player, session.id(), session.guard(), session.menu()))
            BackpackDebtPolicy.send(player, session.token());
        MultiBackpackViews.refreshDebt(player);
    }

    private static boolean canUse(ServerPlayer player, BackpackId id, Predicate<ServerPlayer> guard,
                                  AbstractContainerMenu menu) {
        if (!player.isAlive() || player.containerMenu != menu || !ContainerAccess.supports(menu)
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
        if (stack.isEmpty() || player.isSpectator() || !player.isAlive()) return false;
        if (BackpackDebtPolicy.applyPickup(player, stack)) refreshDebt(player);
        if (stack.isEmpty()) return true;
        if (player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL || !BackpackPolicy.allowsAutoPickup(player))
            return false;
        var key = new StackKey(stack);
        if (key.individual()) return false;
        var id = BackpackId.personal(player.getUUID());
        var storage = BackpackStorage.existing(player.serverLevel().getServer(), id);
        if (storage == null || !storage.autoPickup() || storage.count(key).signum() == 0) return false;
        storage.deposit(key, BigInteger.valueOf(stack.getCount()));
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

    record RecipeAccess(BackpackId id, BackpackStorage data) {}

    static RecipeAccess recipeAccess(ServerPlayer player, RecipeBookMenu<?, ?> menu) {
        if (player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
            || !BackpackPolicy.allowsRecipeBook() || MultiBackpackViews.active(player)) return null;
        var personal = BackpackId.personal(player.getUUID());
        var storage = player.serverLevel().getServer();
        var preferences = BackpackStorage.existing(storage, personal);
        if (preferences != null && !preferences.recipeInputsEnabled()) return null;
        var panel = SESSIONS.get(player);
        if (panel != null && panel.panel() && panel.menu() == menu) {
            return !panel.data().deleted() && canUse(player, panel.id(), panel.guard(), menu) ? new RecipeAccess(panel.id(), panel.data()) : null;
        }
        if (!BackpackPolicy.allowsDirectAccess() || !canUse(player, personal, ignored -> true, menu)) return null;
        return preferences == null ? null : new RecipeAccess(personal, preferences);
    }

    static boolean recipeSourceWasShown(ServerPlayer player, RecipeBookMenu<?, ?> menu, BackpackId id) {
        var hint = RECIPE_HINTS.get(player);
        return hint != null && hint.menu().get() == menu && hint.id().equals(id);
    }

    static void recipeStockChanged(ServerPlayer player, RecipeAccess access, StackKey key) {
        notifyStock(player, access.id(), access.data(), key, true, false);
    }

    static RecipeAccess overflowAccess(ServerPlayer player, AbstractContainerMenu menu, BackpackMenuOverflow.Origin origin) {
        if (player.containerMenu != menu || !ContainerAccess.supports(menu)
            || !player.isAlive() || player.hasDisconnected() || !connected.test(player)
            || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL || MultiBackpackViews.active(player)) return null;
        var server = player.serverLevel().getServer();
        if (origin != null) {
            if (origin.source() == null || origin.menu().get() != menu || !canUse(player, origin.source(), origin.guard(), menu)) return null;
            var data = BackpackStorage.existing(server, origin.source());
            return data == null || data.deleted() ? null : new RecipeAccess(origin.source(), data);
        }
        if (!BackpackPolicy.allowsDirectAccess()) return null;
        var id = BackpackId.personal(player.getUUID());
        var data = BackpackStorage.get(server, id);
        return data == null || data.deleted() ? null : new RecipeAccess(id, data);
    }

    static void rememberRecipeOverflow(ServerPlayer player, RecipeBookMenu<?, ?> menu, RecipeAccess access,
                                       ItemStack stack, int newSharedAmount) {
        if (access.id().kind() != BackpackId.Kind.SHARED || newSharedAmount <= 0) return;
        var session = SESSIONS.get(player);
        if (session != null && session.id().equals(access.id()) && session.menu() == menu) {
            BackpackMenuOverflow.rememberSharedOrigin(menu, stack, session.id(), session.guard(), newSharedAmount);
        }
    }

    private static void recipeSettings(ServerPlayer player, Action action) {
        if (!connected.test(player)) return;
        boolean available = BackpackPolicy.allowsRecipeBook();
        var server = player.serverLevel().getServer();
        var id = BackpackId.personal(player.getUUID());
        var data = available ? BackpackStorage.existing(server, id) : null;
        if (available && action.kind() == SET_RECIPE_SETTINGS) {
            data = BackpackStorage.get(server, id);
            if (data == null) available = false;
            else data.recipeInputsEnabled(!data.recipeInputsEnabled());
        }
        String state = !available ? "locked" : data == null || data.recipeInputsEnabled() ? "on" : "off";
        transport.accept(player, new Stock(RECIPE_STATE, 0, ItemStack.EMPTY, state, true));
    }

    private static void recipeMaterials(ServerPlayer player, Action action) {
        if (!(player.containerMenu instanceof RecipeBookMenu<?, ?> menu) || menu.containerId != action.menuId()
            || !player.isAlive() || !connected.test(player)) return;
        var access = recipeAccess(player, menu);
        StringBuilder entries = new StringBuilder();
        if (access != null && BackpackRecipes.supports(menu)) {
            RECIPE_HINTS.put(player, new RecipeHint(new java.lang.ref.WeakReference<>(menu), access.id()));
            BackpackRecipes.materialBudget(access.data().ledger(), key -> !BackpackDebtPolicy.blocks(player, key)).forEach((id, count) ->
                entries.append(id).append(':').append(count).append(';'));
        } else RECIPE_HINTS.remove(player);
        String fingerprint;
        try {
            fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(entries.toString().getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new AssertionError(ex);
        }
        if (fingerprint.equals(action.query())) return;
        int menuId = menu.containerId;
        transport.accept(player, new Stock(RECIPE_RESET, menuId, ItemStack.EMPTY, "", false));
        int begin = 0;
        while (begin < entries.length()) {
            int end = Math.min(begin + 6000, entries.length());
            if (end < entries.length()) end = entries.lastIndexOf(";", end - 1) + 1;
            transport.accept(player, new Stock(RECIPE_BATCH, menuId, ItemStack.EMPTY, entries.substring(begin, end), false));
            begin = end;
        }
        transport.accept(player, new Stock(RECIPE_END, menuId, ItemStack.EMPTY, fingerprint, false));
    }

    /** All actions use the server-authorized session; packets cannot select a shared bag. */
    public static void handle(ServerPlayer player, Action action) {
        if (action.kind() == LITEMATICA_COUNTS) {
            if (connected.test(player)) {
                var reply = LitematicaStockCounts.request(player, action);
                if (reply != null) transport.accept(player, reply);
            }
            return;
        }
        if (action.kind() == COMPAT_FETCH) {
            compatFetch(player, action);
            return;
        }
        if (action.kind() == WORLD_PICK) {
            pickWorld(player, action);
            return;
        }
        if (action.session() != 0 && MultiBackpackViews.handle(player, action)) return;
        if (action.kind() == GET_RECIPE_SETTINGS || action.kind() == SET_RECIPE_SETTINGS) {
            recipeSettings(player, action);
            return;
        }
        if (action.kind() == RECIPE_MATERIALS) {
            recipeMaterials(player, action);
            return;
        }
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
            if (!player.isSpectator() && !MultiBackpackViews.active(player)) stashSlot(player, action);
            return;
        }
        var session = SESSIONS.get(player);
        if (session == null || session.token() != action.session()) {
            if (action.kind() == VIEW_POLL && connected.test(player))
                transport.accept(player, signal(HIDE, action.session()));
            return;
        }
        if (action.kind() == CLOSE) {
            SESSIONS.remove(player);
            return;
        }
        if (session.data().deleted() || !canUse(player, session.id(), session.guard(), session.menu())) {
            revoke(player, session);
            return;
        }
        if (action.kind() == VIEW_POLL) return;
        if (action.kind() == INDIVIDUAL_PAGE) {
            sendPage(player, session, action.slot(), action.menuId(), action.query(), action.rightClick());
            return;
        }
        if (player.isSpectator()) return; // Catalog and pagination only; never mutate a slot or the ledger.
        var menu = session.menu();
        var data = session.data();
        if (action.stack().isEmpty()) return;
        var key = new StackKey(action.stack());
        if (BackpackPackets.withdraws(action) && BackpackDebtPolicy.blocks(player, key)) {
            transport.accept(player, new Stock(VIEW_ACK, session.token(), ItemStack.EMPTY, "", false));
            return;
        }
        if (action.kind() == SCROLL_MATCHING) {
            if (!BackpackScrollTransfer.allowed(player, menu, action)) return;
            var slots = BackpackMatchingTransfer.slots(player, menu, action.slot(), key);
            boolean moved;
            if (action.rightClick()) {
                moved = BackpackMatchingTransfer.deposit(slots, key, data);
            } else {
                int capacity = BackpackMatchingTransfer.capacity(slots, key);
                int offered = data.count(key).min(BigInteger.valueOf(capacity)).intValueExact();
                if (offered == 0) return;
                data.ledger(key); // Validate storage before inventory mutation.
                int accepted = BackpackMatchingTransfer.insert(slots, key, offered);
                moved = accepted > 0;
                if (moved) data.applyDeltas(Map.of(key, BigInteger.valueOf(-accepted)));
            }
            if (moved) {
                menu.broadcastChanges();
                notifyStock(player, session.id(), data, key, true, false);
            }
            return;
        }
        if (action.kind() == SCROLL_TRANSFER) {
            if (!BackpackScrollTransfer.allowed(player, menu, action)) return;
            boolean moved = action.rightClick()
                ? BackpackScrollTransfer.deposit(player, menu, action.slot(), key, data)
                : action.slot() == -1 && data.ledger(key).pickUp(key, BackpackScrollTransfer.limit(key), false,
                    n -> BackpackScrollTransfer.putInInventory(player, key, n)) > 0;
            if (moved) {
                menu.broadcastChanges();
                notifyStock(player, session.id(), data, key, true, false);
            }
            return;
        }
        if (action.kind() == FILL_SLOT) {
            var fill = BackpackGestures.prepareFill(player, menu, action, key);
            if (fill != null && data.ledger(key).pickUp(key, fill.capacity(), false, amount -> {
                fill.apply(key, amount);
                return amount;
            }) > 0) {
                menu.broadcastChanges();
                notifyStock(player, session.id(), data, key, true, false);
            }
            return;
        }
        var ledger = data.ledger(key);
        var inventory = player.getInventory();
        var cursor = menu.getCarried();
        boolean changed = false;
        switch (action.kind()) {
            case DEPOSIT_HOTBAR -> {
                if (session.panel()) return;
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
                        BackpackMenuOverflow.rememberSharedOrigin(menu, menu.getCarried(), session.id(), session.guard(), n);
                        return n;
                    }) != 0;
                }
            }
            default -> { return; }
        }
        if (changed) {
            // Uses vanilla carried-item and slot synchronization, including menu close handling.
            menu.broadcastChanges();
        }
        notifyStock(player, session.id(), data, key, changed, true);
    }

    private static void compatFetch(ServerPlayer player, Action action) {
        var id = BackpackId.personal(player.getUUID());
        if (player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL || !BackpackPolicy.allowsCompatAutoFetch()
            || !canUse(player, id, ignored -> true, player.inventoryMenu)
            || !player.inventoryMenu.getCarried().isEmpty()) return;
        var inventory = player.getInventory();
        if (action.session() != 0 || action.menuId() != player.inventoryMenu.containerId
            || action.slot() != inventory.selected || action.rightClick()) return;
        int tick = player.getServer().getTickCount();
        if (tick - NEXT_COMPAT_FETCH.getOrDefault(player, tick) < 0) return;
        NEXT_COMPAT_FETCH.put(player, tick + 5);
        var requested = action.stack();
        boolean placement = action.query().equals("placement");
        boolean restockMain = action.query().equals("main");
        boolean restockOffhand = action.query().equals("offhand");
        if (requested.isEmpty() || requested.getCount() != 1
            || !placement && !restockMain && !restockOffhand
            || placement && !(requested.getItem() instanceof BlockItem)
            || !requested.getComponentsPatch().isEmpty() || !requested.isStackable()
            || !requested.getItem().isEnabled(player.level().enabledFeatures())
            || inventory.contains(requested)) return;
        var key = new StackKey(requested);
        if (key.individual() || BackpackDebtPolicy.blocks(player, key)) return;
        int slot = restockMain ? inventory.selected
            : restockOffhand ? Inventory.SLOT_OFFHAND : inventory.getFreeSlot();
        if (slot < 0 || !inventory.getItem(slot).isEmpty()) return;
        var data = BackpackStorage.existing(player.getServer(), id);
        if (data == null) return;
        if (data.ledger(key).pickUp(key, requested.getMaxStackSize(), false, amount -> {
            inventory.setItem(slot, key.stack(amount));
            inventory.setChanged();
            return amount;
        }) > 0) {
            player.inventoryMenu.broadcastChanges();
            notifyStock(player, id, data, key, true, false);
        }
    }

    private static void pickWorld(ServerPlayer player, Action action) {
        var id = BackpackId.personal(player.getUUID());
        if (player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL
            || action.session() != 0 || !BackpackPolicy.allowsDirectAccess()
            || !canUse(player, id, ignored -> true, player.inventoryMenu)) return;
        var key = BackpackGestures.pickWorldKey(player, action.stack());
        if (key == null || BackpackDebtPolicy.blocks(player, key)) return;
        var server = player.serverLevel().getServer();
        var data = BackpackStorage.existing(server, id);
        if (data == null || data.count(key).signum() <= 0) return;
        var destination = BackpackGestures.prepareWorldDestination(player, key);
        if (destination == null) return; // A full hotbar and inventory must not lose an existing stack.
        if (data.ledger(key).pickUp(key, key.individual() ? 1 : key.stack(1).getMaxStackSize(), false, amount -> {
            destination.accept(amount);
            return amount;
        }) > 0) notifyStock(player, id, data, key, true, false);
    }

    private static void stashSlot(ServerPlayer player, Action action) {
        var menu = player.containerMenu;
        if (menu.containerId != action.menuId() || action.slot() < 0 || action.slot() >= menu.slots.size()
            || action.stack().isEmpty() || !menu.getCarried().isEmpty()) return;
        var bagSession = SESSIONS.get(player);
        BackpackId id;
        BackpackStorage data;
        if (action.session() != 0) {
            if (bagSession == null || bagSession.data().deleted() || bagSession.token() != action.session()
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

        var key = BackpackSlotStash.move(player, menu, action, data);
        if (key != null) notifyStock(player, id, data, key, true, false);
    }

    private static void notifyStock(ServerPlayer player, BackpackId id, BackpackStorage data, StackKey key, boolean changed, boolean response) {
        if (changed) MultiBackpackViews.stockChanged(player.serverLevel().getServer(), Set.of(id), Set.of(key));
        notifySingle(player, id, data, key, changed, response);
    }

    static void singleStockChanged(ServerPlayer player, BackpackId id, BackpackStorage data, StackKey key) {
        notifySingle(player, id, data, key, true, false);
    }

    private static void notifySingle(ServerPlayer player, BackpackId id, BackpackStorage data, StackKey key, boolean changed, boolean response) {
        String count = data.count(key).toString();
        for (var viewer : player.serverLevel().getServer().getPlayerList().getPlayers()) {
            var session = SESSIONS.get(viewer);
            if (session == null || !session.id().equals(id) || (viewer != player && !changed)) continue;
            if (data.deleted() || !canUse(viewer, session.id(), session.guard(), session.menu())) {
                revoke(viewer, session);
                continue;
            }
            if (!CatalogStock.grouped(key)) {
                transport.accept(viewer, new Stock(PAGE_CHANGED, session.token(), ItemStack.EMPTY, "", viewer == player && response));
            } else {
                transport.accept(viewer, new Stock(STOCK, session.token(), key.stack(1), count, viewer == player && response));
            }
        }
    }

    private static void sendPage(ServerPlayer player, Session session, int page, int ticket, String query, boolean sort) {
        if (page < 0 || ticket <= 0 || (long) page * 45 >= Integer.MAX_VALUE) return;
        String reply = Integer.toString(ticket);
        transport.accept(player, new Stock(PAGE_START, session.token(), ItemStack.EMPTY, reply, false));
        if (!IndependentCatalogPager.allowRequest(player)) {
            transport.accept(player, new Stock(PAGE_END, session.token(), ItemStack.EMPTY, reply + ":-2", false));
            return;
        }
        var entries = session.data().independentEntries();
        var ordered = sort ? IndependentSortSnapshot.get(player, session.token(), java.util.List.of(session.data()), entries) : null;
        boolean fallback = sort && ordered == null;
        var window = IndependentCatalogPager.read(ordered == null ? entries : ordered, page, query);
        for (var stack : window.items())
            transport.accept(player, new Stock(PAGE_ITEM, session.token(), stack, "1", false));
        transport.accept(player, new Stock(PAGE_END, session.token(), ItemStack.EMPTY,
            reply + ":" + window.exactSize() + (fallback ? ":limit" : ""), window.exactSize() < 0));
    }
}
