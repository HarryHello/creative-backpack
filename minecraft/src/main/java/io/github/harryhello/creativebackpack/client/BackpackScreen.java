package io.github.harryhello.creativebackpack.client;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.Util;
import org.lwjgl.glfw.GLFW;
import io.github.harryhello.creativebackpack.ContainerAccess;
import io.github.harryhello.creativebackpack.StackKey;
import io.github.harryhello.creativebackpack.IndependentDisplayGroups;
import io.github.harryhello.creativebackpack.core.StockCountLabel;
import io.github.harryhello.creativebackpack.core.CatalogPageCache;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTab.Type;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackScreen extends InventoryScreen {
    static final int WIDTH = 195, HEIGHT = 136;
    private static final int COLS = 9, ROWS = 5, SLOT = 18;
    private static final int GRID_X = 9, GRID_Y = 18, HOTBAR_Y = 112, TRACK_X = 175, SCROLL_TRAVEL = 95;
    private static final int SEARCH_CELL = 6, INVENTORY_CELL = 13;
    private static final String SPRITES = "container/creative_inventory/";
    private final Consumer<Action> send;
    private final long session;
    private final boolean multi;
    private final AbstractContainerScreen<?> host;
    private int chestHeight, chestRows = ROWS, chestTabHeight = 28;
    private final Map<Integer, SourceLabel> sources = new LinkedHashMap<>();
    private record SourceLabel(Component name, boolean extract, boolean insert) {}
    private int destination = -1, viewPoll;
    private StackKey detailKey;
    private Map<Integer, BigInteger> detail = Map.of();
    private long nextLookup, detailExpires;
    private final FadedItemLayer fadedItems = new FadedItemLayer();
    private final Map<StackKey, BigInteger> counts = new LinkedHashMap<>();
    private record DebtLabel(String amount, String compact) {}
    private final Map<net.minecraft.world.item.Item, DebtLabel> debts = new LinkedHashMap<>();

    private DebtLabel debt(StackKey key) { return debts.get(key.stack(1).getItem()); }
    private final List<CreativeModeTab[]> pages = new ArrayList<>();
    private List<CreativeModeTab> groups = List.of();
    private List<StackKey> items = List.of();
    private CreativeModeTab current;
    private EditBox search;
    private int page, row;
    private boolean showOperatorCatalog;
    private boolean independentSorted;
    private final CatalogPageCache<StackKey> stash = new CatalogPageCache<>();
    private final List<StackKey> stashReply = new ArrayList<>();
    private int nextPageTicket, pendingPageTicket, pendingPage, receivingTicket;
    private long pageDeadline, queryAfter;
    private String lastSearchText, lastWireQuery;
    private boolean catalogDirty, scrolling, navigationClick;
    private long stockReplyDeadline, viewerTransitionUntil;

    public BackpackScreen(Player player, long session, Consumer<Action> send, boolean multi) {
        this(player, session, send, multi, null);
    }

    BackpackScreen(Player player, long session, Consumer<Action> send, boolean multi, AbstractContainerScreen<?> host) {
        super(player);
        this.host = host;
        this.session = session;
        this.send = send;
        this.multi = multi;
    }

    long session() { return session; }

    private boolean embedded() { return host != null; }
    private AbstractContainerMenu activeMenu() { return embedded() ? host.getMenu() : menu; }
    boolean searchFocused() { return search != null && (isSearch() || individual()) && search.isFocused(); }
    void blurSearch() { if (search != null) search.setFocused(false); }
    void disposePanel() { fadedItems.close(); }
    void tickPanel() {
        if (++viewPoll >= 20) {
            viewPoll = 0;
            send.accept(new Action(VIEW_POLL, session, 0, false, ItemStack.EMPTY));
        }
        if (search != null && viewPoll == 0) refreshOperatorCatalog();
        requestVisiblePages();
    }

    @Override protected void init() {
        if (!embedded()) super.init();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != (embedded() ? host : this)) return;
        showOperatorCatalog = OperatorCatalogVisibility.showOperatorCatalog(minecraft);
        CreativeModeTabs.tryRebuildTabContents(minecraft.level.enabledFeatures(), showOperatorCatalog, minecraft.level.registryAccess());
        groups = CreativeModeTabs.tabs();
        arrangeTabs();
        if (current == null || !groups.contains(current)) current = CreativeModeTabs.getDefaultTab();
        page = pageOf(current);
        String previous = search == null ? "" : search.getValue();
        search = new EditBox(font, panelX() + 82, panelY() + 6, 80, 9, Component.translatable("itemGroup.search"));
        search.setMaxLength(50);
        search.setBordered(false);
        search.setTextColor(0xffffff);
        search.setFocused(isSearch() || individual());
        search.setValue(previous);
        search.setResponder(ignored -> {
            resetStash(true);
            rebuild(true);
        });
        rebuild(false);
    }

    @Override public void onClose() {
        send.accept(new Action(CLOSE, session, 0, false, ItemStack.EMPTY));
        super.onClose();
    }

    @Override public void removed() {
        if (Util.getMillis() >= viewerTransitionUntil)
            send.accept(new Action(CLOSE, session, 0, false, ItemStack.EMPTY));
        fadedItems.close();
        super.removed();
    }

    @Override public void containerTick() {
        if (minecraft.gameMode == null || minecraft.player == null || !minecraft.player.isAlive()) {
            onClose();
            return;
        }
        super.containerTick();
        tickPanel();
    }

    private void arrangeTabs() {
        pages.clear();
        var base = new CreativeModeTab[14];
        var extra = new ArrayList<CreativeModeTab>();
        for (var group : groups) {
            switch (group.getType()) {
                case INVENTORY -> { if (!embedded() || combinedChest()) base[INVENTORY_CELL] = group; }
                case SEARCH -> base[SEARCH_CELL] = group;
                default -> {
                    ResourceLocation id = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(group);
                    int col = group.column();
                    if (id != null && id.getNamespace().equals("minecraft") && col >= 0 && col < 7) {
                        int cell = (group.row() == CreativeModeTab.Row.TOP ? 0 : 7) + col;
                        if (cell != SEARCH_CELL && cell != INVENTORY_CELL && base[cell] == null) {
                            base[cell] = group;
                            continue;
                        }
                    }
                    extra.add(group);
                }
            }
        }
        pages.add(base);
        var available = base;
        for (var group : extra) {
            int cell = nextFreeCell(available);
            if (cell == -1) {
                available = new CreativeModeTab[14];
                available[SEARCH_CELL] = base[SEARCH_CELL];
                available[INVENTORY_CELL] = base[INVENTORY_CELL];
                pages.add(available);
                cell = nextFreeCell(available);
            }
            available[cell] = group;
        }
    }

    private static int nextFreeCell(CreativeModeTab[] tabs) {
        for (int i = 0; i < tabs.length; i++)
            if (i != SEARCH_CELL && i != INVENTORY_CELL && tabs[i] == null) return i;
        return -1;
    }

    private int pageOf(CreativeModeTab group) {
        for (int p = 0; p < pages.size(); p++)
            for (var tab : pages.get(p)) if (tab == group) return p;
        return 0;
    }

    private boolean individual() { return current != null && current.getType() == Type.HOTBAR; }
    private boolean survival() { return current != null && current.getType() == Type.INVENTORY; }
    private boolean isSearch() { return current != null && current.getType() == Type.SEARCH; }
    private boolean showsQuery() { return isSearch() || individual(); }
    private boolean canScroll() { return individual() || current.canScroll(); }

    private void refreshOperatorCatalog() {
        boolean visible = OperatorCatalogVisibility.showOperatorCatalog(minecraft);
        if (showOperatorCatalog == visible) return;
        showOperatorCatalog = visible;
        CreativeModeTabs.tryRebuildTabContents(minecraft.level.enabledFeatures(), visible, minecraft.level.registryAccess());
        groups = CreativeModeTabs.tabs();
        arrangeTabs();
        if (!groups.contains(current)) select(CreativeModeTabs.getDefaultTab());
        page = pageOf(current);
        rebuild(false);
    }

    private int panelX() { return embedded() ? 0 : survival() ? leftPos : (width - WIDTH) / 2; }
    private int panelY() { return embedded() ? 0 : survival() ? topPos : (height - HEIGHT) / 2; }
    void chestLayout(int upper, int rows, int tabs) {
        boolean changed = combinedChest() != (upper != 0);
        chestHeight = upper;
        chestRows = rows;
        chestTabHeight = tabs;
        if (changed) {
            arrangeTabs();
            page = pageOf(current);
        }
        row = Math.min(row, maxRow());
    }

    boolean isChestInventoryTab() { return chestHeight != 0 && survival(); }
    private boolean combinedChest() { return chestHeight != 0; }
    private int visibleRows() { return combinedChest() ? chestRows : ROWS; }
    int catalogHeight() { return HEIGHT - (ROWS - visibleRows()) * SLOT; }
    int hotbarY() { return HOTBAR_Y - (ROWS - visibleRows()) * SLOT; }
    private int scrollTravel() { return SCROLL_TRAVEL - (ROWS - visibleRows()) * SLOT; }

    private int panelWidth() { return survival() ? imageWidth : WIDTH; }
    private int panelHeight() { return survival() && !combinedChest() ? imageHeight : catalogHeight(); }

    private void select(CreativeModeTab group) {
        if (group == null || current == group) return;
        clearDraggingState();
        setDragging(false);
        setFocused(null);
        hoveredSlot = null;
        current = group;
        scrolling = false;
        search.setFocused(isSearch() || individual());
        search.setValue("");
        rebuild(true);
        resetStash(true);
    }

    boolean sortIndependentAt(double mx, double my) {
        // Sorting mods may call this only for our virtual grid, not any real vanilla slot.
        if (!individual() || search == null || !in(mx, my, panelX() + GRID_X - 1, panelY() + GRID_Y - 1,
                COLS * SLOT, visibleRows() * SLOT)) return false;
        return independentSorted || toggleIndependentSort();
    }

    private boolean toggleIndependentSort() {
        if (!individual() || minecraft.player == null || !activeMenu().getCarried().isEmpty()) return false;
        independentSorted = !independentSorted;
        row = 0;
        resetStash(true);
        return true;
    }

    private void resetStash(boolean queryChanged) {
        if (queryChanged) {
            stash.clear();
            queryAfter = Util.getMillis() + 120;
        } else stash.invalidate();
        pendingPageTicket = receivingTicket = 0;
        stashReply.clear();
    }

    private void requestVisiblePages() {
        if (search == null || !showsQuery() || waitingForStock()) return;
        long now = Util.getMillis();
        if (now < queryAfter || (pendingPageTicket != 0 && now < pageDeadline)) return;
        pendingPageTicket = receivingTicket = 0;
        int first = row * COLS - items.size(), last = first + COLS * visibleRows() - 1;
        if ((last < 0 || stash.size() == 0) && stash.wants(0)) {
            askStashPage(0, now);
        } else if (last >= 0) {
            int a = Math.max(0, first) / CatalogPageCache.PAGE_SIZE;
            int b = last / CatalogPageCache.PAGE_SIZE;
            for (int target : new int[] {a, b, b + 1, a - 1, b + 2}) {
                if (stash.wants(target)) {
                    askStashPage(target, now);
                    break;
                }
            }
        }
    }

    private void askStashPage(int target, long now) {
        if (nextPageTicket == Integer.MAX_VALUE) nextPageTicket = 0;
        pendingPageTicket = ++nextPageTicket;
        pendingPage = target;
        pageDeadline = now + 3000;
        queryAfter = now + 55;
        send.accept(new Action(INDIVIDUAL_PAGE, session, pendingPageTicket, target, individual() && independentSorted, ItemStack.EMPTY, wireQuery()));
    }

    /** Dedicated servers don't know the client's language; include matching registry aliases when they fit. */
    private String wireQuery() {
        String raw = search.getValue().strip().toLowerCase(Locale.ROOT);
        if (raw.equals(lastSearchText)) return lastWireQuery;
        lastSearchText = raw;
        var query = new StringBuilder(raw);
        if (!raw.isEmpty() && !raw.startsWith("#")) {
            int aliases = 0;
            for (var item : BuiltInRegistries.ITEM) {
                if (!item.getDefaultInstance().getHoverName().getString().toLowerCase(Locale.ROOT).contains(raw)) continue;
                var id = BuiltInRegistries.ITEM.getKey(item).toString();
                if (id.contains(raw) || query.length() + id.length() + 1 > MAX_QUERY_CHARS) continue;
                query.append('\n').append(id);
                if (++aliases == 64) break;
            }
        }
        return lastWireQuery = query.toString();
    }

    public void accept(Stock message) {
        switch (message.kind()) {
            case VIEW_RESET -> {
                sources.clear();
                counts.clear();
                resetStash(false);
                destination = -1;
                catalogDirty = true;
                detailKey = null;
                return;
            }
            case VIEW_SOURCE -> {
                String[] parts = message.count().split("\n", 4);
                if (parts.length != 4 || parts[1].length() != 2) return;
                int i = Integer.parseInt(parts[0]);
                Component name = switch (parts[2]) {
                    case "p" -> Component.translatable("creative_backpack.view.personal");
                    case "s" -> Component.translatable("creative_backpack.view.shared", i + 1);
                    default -> Component.literal(parts[3]);
                };
                sources.put(i, new SourceLabel(name, parts[1].charAt(0) == '1', parts[1].charAt(1) == '1'));
                return;
            }
            case VIEW_END -> {
                destination = Integer.parseInt(message.count());
                if (message.response()) stockReplyDeadline = 0;
                return;
            }
            case VIEW_DETAIL -> {
                if (message.stack().isEmpty()) return;
                detailKey = new StackKey(message.stack());
                var countsBySource = new LinkedHashMap<Integer, BigInteger>();
                for (var pair : message.count().split(";")) {
                    if (pair.isEmpty()) continue;
                    int sep = pair.indexOf(':');
                    countsBySource.put(Integer.parseInt(pair.substring(0, sep)), new BigInteger(pair.substring(sep + 1)));
                }
                detail = countsBySource;
                detailExpires = Util.getMillis() + 1500;
                return;
            }
            case VIEW_ACK -> { stockReplyDeadline = 0; return; }
            case PAGE_START -> {
                receivingTicket = pendingPageTicket != 0 && message.count().equals(Integer.toString(pendingPageTicket))
                    ? pendingPageTicket : 0;
                stashReply.clear();
                return;
            }
            case PAGE_ITEM -> {
                if (receivingTicket != 0 && stashReply.size() < CatalogPageCache.PAGE_SIZE)
                    stashReply.add(new StackKey(message.stack()));
                return;
            }
            case PAGE_END -> {
                String prefix = Integer.toString(receivingTicket) + ":";
                if (receivingTicket != 0 && message.count().startsWith(prefix)) {
                    String extent = message.count().substring(prefix.length());
                    if (extent.endsWith(":limit") && independentSorted) {
                        independentSorted = false;
                        row = 0;
                        resetStash(true);
                        minecraft.player.displayClientMessage(Component.translatable("creative_backpack.independent.sort_limit"), true);
                        return;
                    }
                    int exact = Integer.parseInt(extent);
                    if (exact == -2) queryAfter = Util.getMillis() + 75; // server rate-limit retry
                    else {
                        stash.put(pendingPage, stashReply, exact);
                        row = Math.min(row, maxRow());
                    }
                    receivingTicket = pendingPageTicket = 0;
                    stashReply.clear();
                }
                return;
            }
            case PAGE_CHANGED -> {
                if (multi) detailKey = null;
                if (message.response()) stockReplyDeadline = 0;
                resetStash(false);
                return;
            }
            case DEBT_RESET -> {
                catalogDirty |= !debts.isEmpty();
                debts.clear();
                return;
            }
            case DEBT_ITEM -> {
                if (!message.stack().isEmpty() && !message.count().isEmpty()) {
                    String amount = message.count();
                    String compact = amount.indexOf('e') >= 0 ? amount : StockCountLabel.format(new BigInteger(amount));
                    catalogDirty |= debts.put(message.stack().getItem(), new DebtLabel(amount, "-" + compact)) == null;
                }
                return;
            }
            case STOCK -> {}
            default -> { return; }
        }
        if (message.response()) stockReplyDeadline = 0;
        if (message.stack().isEmpty()) {
            catalogDirty |= !counts.isEmpty();
            counts.clear();
        } else {
            var key = new StackKey(message.stack());
            if (multi && key.equals(detailKey)) detailKey = null;
            var count = new BigInteger(message.count());
            if (count.signum() > 0) catalogDirty |= counts.put(key, count) == null;
            else catalogDirty |= counts.remove(key) != null;
        }
    }

    private void rebuild(boolean resetScroll) {
        catalogDirty = false;
        if (survival() || individual()) {
            items = List.of();
        } else {
            var index = new LinkedHashMap<StackKey, Boolean>();
            if (isSearch()) {
                String query = search.getValue().strip().toLowerCase(Locale.ROOT);
                for (var stack : current.getDisplayItems()) add(index, stack, query);
                for (var item : BuiltInRegistries.ITEM)
                    if (item.isEnabled(minecraft.level.enabledFeatures())) add(index, item.getDefaultInstance(), query);
                counts.keySet().forEach(key -> add(index, key.stack(1), query));
                debts.keySet().forEach(item -> add(index, item.getDefaultInstance(), query));
            } else {
                var ids = new java.util.HashSet<net.minecraft.world.item.Item>();
                for (var stack : current.getDisplayItems()) {
                    ids.add(stack.getItem());
                    add(index, stack, "");
                }
                counts.keySet().stream().filter(key -> ids.contains(key.stack(1).getItem()))
                    .forEach(key -> index.putIfAbsent(key, true));
            }
            items = new ArrayList<>(index.keySet());
        }
        row = resetScroll ? 0 : Math.min(row, maxRow());
    }

    private void add(Map<StackKey, Boolean> index, ItemStack stack, String query) {
        if (stack.isEmpty()) return;
        var key = new StackKey(stack);
        if (!counts.containsKey(key)) {
            if (!OperatorCatalogVisibility.allowDefault(minecraft, stack)) return;
            if (stack.is(net.minecraft.world.item.Items.ENCHANTED_BOOK)
                && !IndependentDisplayGroups.groupsExactCopies(stack)) return;
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        boolean matches = query.startsWith("#")
            ? stack.getTags().anyMatch(tag -> tag.location().toString().contains(query.substring(1).trim()))
            : query.isEmpty() || id.contains(query) || stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(query);
        if (matches) index.putIfAbsent(key, true);
    }

    private int maxRow() {
        long total = items.size() + (showsQuery() ? (long) stash.size() : 0L);
        return (int) Math.min((Integer.MAX_VALUE - COLS * visibleRows()) / COLS,
            Math.max(0L, (total + COLS - 1) / COLS - visibleRows()));
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int tabX(int cell) {
        return panelX() + (survival() ? Math.round((panelWidth() - 26) * (cell % 7) / 6f)
            : cell == SEARCH_CELL || cell == INVENTORY_CELL || cell == 5 ? panelWidth() - 27 * (7 - cell % 7) + 1 : 27 * (cell % 7));
    }

    private int tabY(int cell) { return panelY() + (cell < 7 ? -chestHeight - chestTabHeight : panelHeight() - 4); }

    boolean chestTabHit(double mx, double my) {
        return search != null && (tabAt(mx, my) >= 0 || pages.size() > 1
            && in(mx, my, navigationX(), navigationY(), 25, 17));
    }

    private int tabAt(double mx, double my) {
        for (int i = 0; i < 14; i++) {
            if (pages.get(page)[i] != null && in(mx, my, tabX(i), tabY(i) + (i < 7 ? 0 : 4), 26, chestTabHeight))
                return i;
        }
        return -1;
    }

    private static ResourceLocation sprite(String path) { return ResourceLocation.withDefaultNamespace(SPRITES + path); }

    private void drawTab(GuiGraphics gui, int cell, CreativeModeTab group, boolean selected) {
        int x = tabX(cell), y = tabY(cell);
        float tabScale = chestTabHeight / 28f;
        gui.pose().pushPose();
        try {
            gui.pose().translate(x, y, 0);
            gui.pose().scale(1, tabScale, 1);
            gui.blitSprite(sprite("tab_" + (cell < 7 ? "top_" : "bottom_")
                + (selected ? "selected_" : "unselected_") + (cell % 7 + 1)), 0, 0, 26, 32);
            if (tabScale == 1) gui.renderItem(group.getIconItem(), 5, cell < 7 ? 9 : 7);
        } finally {
            gui.pose().popPose();
        }
        if (tabScale < 1) {
            gui.pose().pushPose();
            try {
                gui.pose().translate(x + 13, y + (cell < 7 ? 17 : 15) * tabScale, 0);
                float iconScale = Math.min(1, tabScale + 0.14f);
                gui.pose().scale(iconScale, iconScale, 1);
                gui.renderItem(group.getIconItem(), -8, -8);
            } finally {
                gui.pose().popPose();
            }
        }
    }

    void renderChestCatalogBackground(GuiGraphics gui, float tick, int mx, int my) {
        renderBg(gui, tick, mx, my);
    }

    @Override protected void renderBg(GuiGraphics gui, float tick, int mx, int my) {
        if (search == null) return;
        var tabs = pages.get(page);
        for (int i = 0; i < tabs.length; i++)
            if (tabs[i] != null && tabs[i] != current) drawTab(gui, i, tabs[i], false);
        if (survival()) super.renderBg(gui, tick, mx, my);
        else {
            var texture = (individual() ? CreativeModeTabs.searchTab() : current).getBackgroundTexture();
            if (combinedChest()) {
                int cut = GRID_Y + visibleRows() * SLOT;
                int bottom = GRID_Y + ROWS * SLOT;
                gui.blit(texture, panelX(), panelY() + 3, 0, 3, WIDTH, cut - 3);
                gui.blit(texture, panelX(), panelY() + cut, 0, bottom, WIDTH, HEIGHT - bottom);
            } else gui.blit(texture, panelX(), panelY(), 0, 0, WIDTH, HEIGHT);
            if ((current.showTitle() || individual()) && !multi) {
                var title = tabTitle(current);
                if (showsQuery()) gui.drawString(font, font.plainSubstrByWidth(title.getString(), 72),
                    panelX() + 8, panelY() + 6, 0x404040, false);
                else gui.drawString(font, title, panelX() + 8, panelY() + 6, 0x404040, false);
            }
            if (canScroll())
                gui.blitSprite(sprite(maxRow() == 0 ? "scroller_disabled" : "scroller"),
                    panelX() + TRACK_X, panelY() + GRID_Y + (maxRow() == 0 ? 0 : Math.round(scrollTravel() * row / (float) maxRow())), 12, 15);
        }
        for (int i = 0; i < tabs.length; i++) if (tabs[i] == current) drawTab(gui, i, current, true);
    }

    @Override public void render(GuiGraphics gui, int mx, int my, float tick) {
        if (minecraft.player == null || search == null) return;
        if (survival()) {
            super.render(gui, mx, my, tick);
            drawNavigation(gui, mx, my);
            return;
        }
        if (catalogDirty) rebuild(false);
        if (!embedded()) renderBackground(gui, mx, my, tick);
        else if (!combinedChest()) renderBg(gui, tick, mx, my);
        if (showsQuery()) {
            search.setX(panelX() + 82);
            search.setWidth(80);
            search.render(gui, mx, my, tick);
        }
        int left = panelX(), top = panelY();
        boolean sortHover = individual() && in(mx, my, left + 164, top + 3, 25, 13);
        if (individual()) {
            gui.fill(left + 164, top + 3, left + 189, top + 16,
                sortHover || independentSorted ? 0xffababab : 0xff8a8a8a);
            gui.drawCenteredString(font, "A–Z", left + 176, top + 5, 0xffeeeeee);
        }
        boolean targetHover = false;
        if (multi) {
            targetHover = in(mx, my, left + 7, top + 3, 54, 13);
            var label = targetLabel();
            gui.fill(left + 7, top + 3, left + 61, top + 16, targetHover ? 0xffededed : 0xffd3d3d3);
            gui.drawString(font, font.plainSubstrByWidth(label.getString(), 45), left + 9, top + 6, 0x404040, false);
            gui.drawString(font, ">", left + 54, top + 6, 0x404040, false);
        }
        if (!individual()) renderFadedCatalogItems(gui, left, top);
        ItemStack hovered = ItemStack.EMPTY;
        BigInteger hoveredCount = null;
        StackKey hoveredStock = null;
        for (int i = 0; i < COLS * visibleRows(); i++) {
            int x = left + GRID_X + i % COLS * SLOT, y = top + GRID_Y + i / COLS * SLOT;
            var key = catalogEntry(i);
            boolean hit = in(mx, my, x - 1, y - 1, SLOT, SLOT);
            if (key != null) {
                var stack = key.stack(1);
                boolean independent = independentCell(i);
                BigInteger count = independent ? BigInteger.ONE : counts.getOrDefault(key, BigInteger.ZERO);
                if (independent) {
                    gui.renderItem(stack, x, y);
                    gui.renderItemDecorations(font, stack, x, y);
                } else if (count.signum() > 0) {
                    gui.renderItem(stack, x, y);
                    gui.pose().pushPose();
                    String number = StockCountLabel.format(count);
                    int labelWidth = font.width(number);
                    float scale = Math.min(1f, 16f / (labelWidth + 1));
                    gui.pose().translate(x + 17f, y + 18f, 220f);
                    gui.pose().scale(scale, scale, 1f);
                    gui.drawString(font, number, -labelWidth, -font.lineHeight, 0xffffffff);
                    gui.pose().popPose();
                }
                var due = debts.get(stack.getItem());
                if (due != null) {
                    String label = due.compact();
                    int labelWidth = font.width(label);
                    float scale = Math.min(1f, 16f / (labelWidth + 1));
                    gui.pose().pushPose();
                    gui.pose().translate(x + 17f, y, 221f);
                    gui.pose().scale(scale, scale, 1f);
                    gui.drawString(font, label, -labelWidth, 0, 0xffff5555);
                    gui.pose().popPose();
                }
                if (hit) { hovered = stack; hoveredCount = independent ? null : count; hoveredStock = key; }
            }
            if (hit) renderSlotHighlight(gui, x, y, 0);
        }
        for (int i = 0; !combinedChest() && i < COLS; i++) {
            int x = left + GRID_X + i * SLOT, y = top + hotbarY();
            var stack = minecraft.player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                gui.renderItem(stack, x, y);
                gui.renderItemDecorations(font, stack, x, y);
            }
            if (in(mx, my, x - 1, y - 1, SLOT, SLOT)) {
                hovered = stack;
                hoveredStock = null;
                hoveredCount = null;
                renderSlotHighlight(gui, x, y, 0);
            }
        }
        drawNavigation(gui, mx, my);
        if (sortHover && activeMenu().getCarried().isEmpty())
            gui.renderTooltip(font, Component.translatable(independentSorted ? "creative_backpack.independent.unsort"
                : "creative_backpack.independent.sort"), mx, my);
        var cursor = activeMenu().getCarried();
        if (!cursor.isEmpty() && !embedded()) {
            gui.pose().pushPose();
            gui.pose().translate(0f, 0f, 232f);
            gui.renderItem(cursor, mx - 8, my - 8);
            gui.renderItemDecorations(font, cursor, mx - 8, my - 8);
            gui.pose().popPose();
        } else if (targetHover) {
            gui.renderComponentTooltip(font, List.of(targetLabel(),
                Component.translatable("creative_backpack.view.cycle")), mx, my);
        } else if (cursor.isEmpty() && !hovered.isEmpty()) {
            var due = hoveredStock == null ? null : debts.get(hovered.getItem());
            if (due == null && hoveredCount == null && (!multi || hoveredStock == null)) gui.renderTooltip(font, hovered, mx, my);
            else {
                var info = new ArrayList<>(getTooltipFromContainerItem(hovered));
                if (hoveredCount != null) info.add(Component.translatable("creative_backpack.stored", hoveredCount.toString()));
                if (due != null) info.add(Component.translatable("creative_backpack.debt.blocked", due.amount())
                    .withStyle(net.minecraft.ChatFormatting.RED));
                if (multi && hoveredStock != null && (hoveredCount == null || hoveredCount.signum() > 0))
                    appendBreakdown(info, hoveredStock);
                gui.renderTooltip(font, info, hovered.getTooltipImage(), mx, my);
            }
        }
    }

    private Component targetLabel() {
        var target = sources.get(destination);
        return target == null ? Component.translatable("creative_backpack.view.no_target")
            : Component.translatable("creative_backpack.view.deposit", target.name());
    }

    private void appendBreakdown(List<Component> tooltip, StackKey key) {
        long now = Util.getMillis();
        if ((!key.equals(detailKey) || now >= detailExpires) && now >= nextLookup) {
            nextLookup = now + 200;
            send.accept(new Action(VIEW_LOOKUP, session, 0, false, key.stack(1)));
        }
        if (!key.equals(detailKey) || now >= detailExpires) return;
        var extractable = BigInteger.ZERO;
        boolean hasReadOnly = false;
        for (var entry : detail.entrySet()) {
            var source = sources.get(entry.getKey());
            if (source == null) continue;
            tooltip.add(Component.translatable(source.extract() ? "creative_backpack.view.amount" :
                "creative_backpack.view.readonly", source.name(), entry.getValue().toString()));
            if (source.extract()) extractable = extractable.add(entry.getValue());
            else hasReadOnly = true;
        }
        if (hasReadOnly) tooltip.add(Component.translatable("creative_backpack.view.takeable", (debt(key) == null ? extractable : BigInteger.ZERO).toString()));
    }

    private void renderFadedCatalogItems(GuiGraphics gui, int left, int top) {
        int x = left + GRID_X, y = top + GRID_Y;
        for (int i = 0; i < COLS * visibleRows(); i++) {
            var entry = catalogEntry(i);
            if (entry == null || independentCell(i) || counts.containsKey(entry)) continue;
            fadedItems.render(gui, x - 3, y - 3, COLS * SLOT + 6, visibleRows() * SLOT + 6, () -> {
                for (int cell = 0; cell < COLS * visibleRows(); cell++) {
                    var key = catalogEntry(cell);
                    if (key != null && !independentCell(cell) && !counts.containsKey(key)) {
                        gui.renderItem(key.stack(1), x + cell % COLS * SLOT, y + cell / COLS * SLOT);
                    }
                }
            });
            return;
        }
    }

    private static Component tabTitle(CreativeModeTab tab) {
        return tab.getType() == Type.HOTBAR ? Component.translatable("creative_backpack.individual") : tab.getDisplayName();
    }

    private int navigationX() { return panelX() + (combinedChest() ? 130 : embedded() ? 144 : panelWidth() + 2); }
    private int navigationY() { return panelY() + (combinedChest() ? -chestHeight + 1 : embedded() ? panelHeight() + 1 : -21); }

    private void drawNavigation(GuiGraphics gui, int mx, int my) {
        if (pages.size() > 1) {
            int x = navigationX() + 2, y = navigationY() + 4;
            gui.drawString(font, "<", x, y, page > 0 ? 0xffffff : 0x808080);
            gui.drawString(font, ">", x + 12, y, page + 1 < pages.size() ? 0xffffff : 0x808080);
        }
        int cell = tabAt(mx, my);
        if (cell >= 0 && activeMenu().getCarried().isEmpty())
            gui.renderTooltip(font, tabTitle(pages.get(page)[cell]), mx, my);
    }

    BackpackRecipeFocus.Hit recipeFocus(double mx, double my) {
        if (search == null || survival() || !activeMenu().getCarried().isEmpty()) return null;
        if (catalogDirty) rebuild(false);
        int gx = panelX() + GRID_X - 1, gy = panelY() + GRID_Y - 1;
        if (!in(mx, my, gx, gy, COLS * SLOT, visibleRows() * SLOT)) return null;
        int col = (int) (mx - gx) / SLOT, rowOnScreen = (int) (my - gy) / SLOT;
        var key = catalogEntry(rowOnScreen * COLS + col);
        if (key == null) return null;
        // Viewers may temporarily replace this screen and then restore the same instance.
        viewerTransitionUntil = Util.getMillis() + 500;
        return new BackpackRecipeFocus.Hit(key.stack(1), gx + col * SLOT, gy + rowOnScreen * SLOT, SLOT);
    }

    private StackKey catalogEntry(int cell) {
        int index = row * COLS + cell;
        if (index < items.size()) return items.get(index);
        return showsQuery() ? stash.get(index - items.size()) : null;
    }

    private boolean independentCell(int cell) {
        return showsQuery() && row * COLS + cell >= items.size();
    }

    private boolean waitingForStock() { return Util.getMillis() < stockReplyDeadline; }

    private void sendStockAction(int kind, int slot, boolean right, ItemStack stack) {
        if (waitingForStock()) return;
        stockReplyDeadline = Util.getMillis() + 3000;
        send.accept(new Action(kind, session, slot, right, stack.copyWithCount(1)));
    }

    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (survival()) return super.mouseScrolled(mx, my, horizontal, vertical);
        if (in(mx, my, panelX(), panelY(), WIDTH, catalogHeight()) && vertical != 0) {
            row = Math.clamp(row + (vertical > 0 ? -1 : 1), 0, maxRow());
            return true;
        }
        return false;
    }

    boolean scrollStacks(double mx, double my, boolean out) {
        return scrollStacks(mx, my, out, false);
    }

    boolean scrollStacks(double mx, double my, boolean out, boolean matching) {
        if (!BackpackKey.canTransfer() || search == null || !activeMenu().getCarried().isEmpty()) return false;
        var target = middleTarget(mx, my);
        if (target != null) return scrollRealSlot(target, out, matching);
        int gx = panelX() + GRID_X - 1, gy = panelY() + GRID_Y - 1;
        if (survival() || !in(mx, my, gx, gy, COLS * SLOT, visibleRows() * SLOT)) return false;
        if (catalogDirty) rebuild(false);
        int cell = (int) (my - gy) / SLOT * COLS + (int) (mx - gx) / SLOT;
        var key = catalogEntry(cell);
        if (key == null) return false;
        if (out && (debt(key) != null || !independentCell(cell) && !counts.containsKey(key))) return true;
        BackpackKey.send(new Action(matching ? SCROLL_MATCHING : SCROLL_TRANSFER, session, activeMenu().containerId, -1, !out, key.stack(1)));
        return true;
    }

    boolean scrollRealSlot(Slot slot, boolean out) {
        return scrollRealSlot(slot, out, false);
    }

    boolean scrollRealSlot(Slot slot, boolean out, boolean matching) {
        if (!BackpackKey.canTransfer() || slot == null || !activeMenu().getCarried().isEmpty() || slot.getItem().isEmpty()
            || !io.github.harryhello.creativebackpack.ContainerAccess.canStash(minecraft.player, activeMenu(), slot)) return false;
        BackpackKey.send(new Action(matching ? SCROLL_MATCHING : out ? SCROLL_TRANSFER : FILL_SLOT, session, activeMenu().containerId, slot.index,
            out, slot.getItem().copyWithCount(1)));
        return true;
    }

    ItemStack middleSource(double mx, double my) {
        if (search == null || survival()) return ItemStack.EMPTY;
        int gx = panelX() + GRID_X - 1, gy = panelY() + GRID_Y - 1;
        if (!in(mx, my, gx, gy, COLS * SLOT, visibleRows() * SLOT)) return ItemStack.EMPTY;
        if (catalogDirty) rebuild(false);
        int i = (int) (my - gy) / SLOT * COLS + (int) (mx - gx) / SLOT;
        var key = catalogEntry(i);
        return key == null || debt(key) != null || !independentCell(i) && !counts.containsKey(key) ? ItemStack.EMPTY : key.stack(1);
    }

    Slot middleTarget(double mx, double my) {
        if (search == null) return null;
        var live = activeMenu();
        if (survival()) {
            if (getRecipeBookComponent().isVisible() && width < 379) return null;
            return ClientBackpackGestures.slotAt(live, mx - leftPos, my - topPos);
        }
        int gx = panelX() + GRID_X - 1;
        if (!in(mx, my, gx, panelY() + hotbarY() - 1, COLS * SLOT, SLOT)) return null;
        int i = (int) (mx - gx) / SLOT;
        for (var slot : live.slots)
            if (slot.container == minecraft.player.getInventory() && slot.getContainerSlot() == i) return slot;
        return null;
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (minecraft.player == null || search == null) return false;
        if (!embedded() && BackpackKey.canTransfer() && ClientBackpackGestures.isPickButton(button)
            && ClientBackpackGestures.begin(this, session, activeMenu(), button, middleSource(mx, my), middleTarget(mx, my))) return true;
        if (waitingForStock()) return true;
        int cell = tabAt(mx, my);
        if (cell >= 0 && button == 0) {
            navigationClick = true;
            select(pages.get(page)[cell]);
            return true;
        }
        int x = panelX(), y = panelY();
        if (button == 0 && pages.size() > 1 && in(mx, my, navigationX(), navigationY(), 25, 17)) {
            navigationClick = true;
            page = Math.clamp(page + (mx < navigationX() + 12 ? -1 : 1), 0, pages.size() - 1);
            if (!isSearch() && !survival() && pageOf(current) != page) {
                for (int i = 0; i < 14; i++) {
                    if (i == SEARCH_CELL || i == INVENTORY_CELL || pages.get(page)[i] == null) continue;
                    select(pages.get(page)[i]);
                    break;
                }
            }
            return true;
        }
        if (survival()) return BackpackKey.canTransfer() ? super.mouseClicked(mx, my, button) : true;
        if (multi && button == 0 && in(mx, my, x + 7, y + 3, 54, 13)) {
            var targets = sources.entrySet().stream().filter(e -> e.getValue().insert()).map(Map.Entry::getKey).toList();
            if (!targets.isEmpty()) {
                int index = targets.get((targets.indexOf(destination) + 1) % targets.size());
                stockReplyDeadline = Util.getMillis() + 3000;
                send.accept(new Action(VIEW_SELECT, session, index, false, ItemStack.EMPTY));
            }
            return true;
        }
        if (button == 0 && individual() && in(mx, my, x + 164, y + 3, 25, 13))
            return toggleIndependentSort();
        if ((isSearch() || individual()) && search.mouseClicked(mx, my, button)) return true;
        if (button != 0 && button != 1) return false;
        if (canScroll() && in(mx, my, x + TRACK_X, y + GRID_Y, 14, 112 - (ROWS - visibleRows()) * SLOT)) {
            if (button == 0 && maxRow() > 0) {
                scrolling = true;
                scrollTo(my);
            }
            return true;
        }
        int gx = x + GRID_X - 1, gy = y + GRID_Y - 1;
        if (in(mx, my, gx, gy, COLS * SLOT, visibleRows() * SLOT)) {
            if (catalogDirty) rebuild(false);
            var cursor = activeMenu().getCarried();
            int i = ((int) (my - gy) / SLOT) * COLS + (int) (mx - gx) / SLOT;
            var key = catalogEntry(i);
            if (!BackpackKey.canTransfer()) return true;
            if (!cursor.isEmpty()) sendStockAction(DEPOSIT_CURSOR, 0, button == 1, cursor);
            else if (key != null && debt(key) == null && (independentCell(i) || counts.containsKey(key))) sendStockAction(PICK_UP, 0, button == 1, key.stack(1));
            return true;
        }
        if (in(mx, my, gx, y + hotbarY() - 1, COLS * SLOT, SLOT)) {
            if (!BackpackKey.canTransfer()) return true;
            int slot = (int) (mx - gx) / SLOT;
            if (embedded()) {
                var live = activeMenu();
                for (var entry : live.slots) {
                    if (entry.container != minecraft.player.getInventory() || entry.getContainerSlot() != slot) continue;
                    minecraft.gameMode.handleInventoryMouseClick(live.containerId, entry.index, button,
                        hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP, minecraft.player);
                    break;
                }
            } else if (hasShiftDown() && activeMenu().getCarried().isEmpty()) {
                var stack = minecraft.player.getInventory().getItem(slot);
                if (!stack.isEmpty()) sendStockAction(DEPOSIT_HOTBAR, slot, button == 1, stack);
            } else minecraft.gameMode.handleInventoryMouseClick(menu.containerId, InventoryMenu.USE_ROW_SLOT_START + slot,
                button, ClickType.PICKUP, minecraft.player);
            return true;
        }
        return false;
    }

    private void scrollTo(double my) {
        float progress = (float) (my - panelY() - GRID_Y - 7.5) / scrollTravel();
        row = Math.round(Math.clamp(progress, 0f, 1f) * maxRow());
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!embedded() && BackpackKey.canTransfer() && ClientBackpackGestures.drag(this, session, button, middleTarget(mx, my))) return true;
        if (navigationClick && button == 0) return true;
        if (!survival() && scrolling && button == 0) { scrollTo(my); return true; }
        return survival() && BackpackKey.canTransfer() && !waitingForStock() && super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        if (!embedded() && ClientBackpackGestures.release(this, button)) return true;
        if (navigationClick && button == 0) { navigationClick = false; return true; }
        if (!survival() && scrolling && button == 0) { scrolling = false; return true; }
        return survival() && BackpackKey.canTransfer() && !waitingForStock() && super.mouseReleased(mx, my, button);
    }

    /** Only real slots represented by this view are eligible; catalog entries never are. */
    boolean stashAt(double mx, double my) {
        return minecraft.player != null && !waitingForStock() && !searchFocused()
            && stashSlot(activeMenu(), middleTarget(mx, my), session);
    }

    static boolean stashSlot(AbstractContainerMenu menu, Slot slot, long session) {
        var game = net.minecraft.client.Minecraft.getInstance();
        if (!BackpackKey.canTransfer() || game.player == null || game.player.containerMenu != menu || slot == null || !menu.getCarried().isEmpty()
            || !ContainerAccess.canStash(game.player, menu, slot) || slot.getItem().isEmpty()) return false;
        BackpackKey.send(new Action(STASH_SLOT, session, menu.containerId, slot.index, false, slot.getItem().copy()));
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (!embedded() && !searchFocused() && BackpackKey.STASH_KEY.matches(key, scan)) {
            double mx = minecraft.mouseHandler.xpos() * width / minecraft.getWindow().getScreenWidth();
            double my = minecraft.mouseHandler.ypos() * height / minecraft.getWindow().getScreenHeight();
            if (stashAt(mx, my)) return true;
        }
        if (survival()) {
            if (BackpackKey.OPEN_KEY.matches(key, scan) && !getRecipeBookComponent().isVisible()
                || !BackpackKey.canTransfer() && (key == GLFW.GLFW_KEY_ESCAPE || minecraft.options.keyInventory.matches(key, scan))) {
                onClose();
                return true;
            }
            return BackpackKey.canTransfer() && !waitingForStock() && super.keyPressed(key, scan, modifiers);
        }
        if (embedded()) return searchFocused() && search.keyPressed(key, scan, modifiers);
        if (key == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        if ((isSearch() || individual()) && search.keyPressed(key, scan, modifiers)) return true;
        if (!isSearch() && !individual() && (minecraft.options.keyInventory.matches(key, scan) || BackpackKey.OPEN_KEY.matches(key, scan))) {
            onClose();
            return true;
        }
        return false;
    }

    @Override public boolean charTyped(char c, int modifiers) {
        return survival() ? BackpackKey.canTransfer() && super.charTyped(c, modifiers) : searchFocused() && search.charTyped(c, modifiers);
    }
}
