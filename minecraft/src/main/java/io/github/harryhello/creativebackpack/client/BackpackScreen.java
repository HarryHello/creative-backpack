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
import io.github.harryhello.creativebackpack.StackKey;
import io.github.harryhello.creativebackpack.core.StockCountLabel;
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
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTab.Type;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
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
    private final Map<Integer, SourceLabel> sources = new LinkedHashMap<>();
    private record SourceLabel(Component name, boolean extract, boolean insert) {}
    private int destination = -1, viewPoll;
    private StackKey detailKey;
    private Map<Integer, BigInteger> detail = Map.of();
    private long nextLookup, detailExpires;
    private final FadedItemLayer fadedItems = new FadedItemLayer();
    private final Map<StackKey, BigInteger> counts = new LinkedHashMap<>();
    private final List<CreativeModeTab[]> pages = new ArrayList<>();
    private List<CreativeModeTab> groups = List.of();
    private List<StackKey> items = List.of();
    private CreativeModeTab current;
    private EditBox search;
    private int page, row, stashPage;
    private boolean stashMore, stashQueryDirty;
    private final List<StackKey> stashItems = new ArrayList<>();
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
        if (individual() && stashQueryDirty && !waitingForStock()) askStashPage(0);
    }

    @Override protected void init() {
        if (!embedded()) super.init();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != (embedded() ? host : this)) return;
        CreativeModeTabs.tryRebuildTabContents(minecraft.level.enabledFeatures(), false, minecraft.level.registryAccess());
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
            if (individual()) stashQueryDirty = true;
            else rebuild(true);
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
        if (minecraft.gameMode.getPlayerMode() != GameType.SURVIVAL) {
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
                case INVENTORY -> { if (!embedded()) base[INVENTORY_CELL] = group; }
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
    private int panelX() { return embedded() ? 0 : survival() ? leftPos : (width - WIDTH) / 2; }
    private int panelY() { return embedded() ? 0 : survival() ? topPos : (height - HEIGHT) / 2; }
    private int panelWidth() { return survival() ? imageWidth : WIDTH; }
    private int panelHeight() { return survival() ? imageHeight : HEIGHT; }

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
        if (individual()) askStashPage(0);
    }

    private void askStashPage(int target) {
        stashPage = target;
        stashQueryDirty = false;
        stockReplyDeadline = Util.getMillis() + 3000;
        send.accept(new Action(INDIVIDUAL_PAGE, session, -1, target, false, ItemStack.EMPTY, search.getValue()));
    }

    public void accept(Stock message) {
        switch (message.kind()) {
            case VIEW_RESET -> {
                sources.clear();
                counts.clear();
                stashItems.clear();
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
            case PAGE_START -> { stashItems.clear(); return; }
            case PAGE_ITEM -> { stashItems.add(new StackKey(message.stack())); return; }
            case PAGE_END -> {
                stashMore = message.response();
                stockReplyDeadline = 0;
                if (individual()) {
                    if (stashItems.isEmpty() && stashPage > 0 && !stashQueryDirty) askStashPage(stashPage - 1);
                    else rebuild(false);
                }
                return;
            }
            case PAGE_CHANGED -> {
                if (multi) detailKey = null;
                if (message.response()) stockReplyDeadline = 0;
                if (individual()) askStashPage(stashPage);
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
        if (survival()) {
            items = List.of();
        } else if (individual()) {
            items = List.copyOf(stashItems);
        } else {
            var index = new LinkedHashMap<StackKey, Boolean>();
            if (isSearch()) {
                String query = search.getValue().strip().toLowerCase(Locale.ROOT);
                for (var stack : current.getDisplayItems()) add(index, stack, query);
                for (var item : BuiltInRegistries.ITEM)
                    if (item.isEnabled(minecraft.level.enabledFeatures())) add(index, item.getDefaultInstance(), query);
                counts.keySet().forEach(key -> add(index, key.stack(1), query));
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

    private static void add(Map<StackKey, Boolean> index, ItemStack stack, String query) {
        if (stack.isEmpty()) return;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        boolean matches = query.startsWith("#")
            ? stack.getTags().anyMatch(tag -> tag.location().toString().contains(query.substring(1).trim()))
            : query.isEmpty() || id.contains(query) || stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(query);
        if (matches) index.putIfAbsent(new StackKey(stack), true);
    }

    private int maxRow() { return Math.max(0, (items.size() + COLS - 1) / COLS - ROWS); }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int tabX(int cell) {
        return panelX() + (survival() ? Math.round((panelWidth() - 26) * (cell % 7) / 6f)
            : cell == SEARCH_CELL || cell == INVENTORY_CELL || cell == 5 ? panelWidth() - 27 * (7 - cell % 7) + 1 : 27 * (cell % 7));
    }

    private int tabY(int cell) { return panelY() + (cell < 7 ? -28 : panelHeight() - 4); }

    private int tabAt(double mx, double my) {
        for (int i = 0; i < 14; i++) {
            if (pages.get(page)[i] != null && in(mx, my, tabX(i), tabY(i) + (i < 7 ? 0 : 4), 26, 28))
                return i;
        }
        return -1;
    }

    private static ResourceLocation sprite(String path) { return ResourceLocation.withDefaultNamespace(SPRITES + path); }

    private void drawTab(GuiGraphics gui, int cell, CreativeModeTab group, boolean selected) {
        int x = tabX(cell), y = tabY(cell);
        gui.blitSprite(sprite("tab_" + (cell < 7 ? "top_" : "bottom_")
            + (selected ? "selected_" : "unselected_") + (cell % 7 + 1)), x, y, 26, 32);
        gui.renderItem(group.getIconItem(), x + 5, y + (cell < 7 ? 9 : 7));
    }

    @Override protected void renderBg(GuiGraphics gui, float tick, int mx, int my) {
        if (search == null) return;
        var tabs = pages.get(page);
        for (int i = 0; i < tabs.length; i++)
            if (tabs[i] != null && tabs[i] != current) drawTab(gui, i, tabs[i], false);
        if (survival()) super.renderBg(gui, tick, mx, my);
        else {
            gui.blit(current.getBackgroundTexture(), panelX(), panelY(), 0, 0, WIDTH, HEIGHT);
            if (current.showTitle() && !multi)
                gui.drawString(font, tabTitle(current), panelX() + 8, panelY() + 6, 0x404040, false);
            if (current.canScroll() && !individual())
                gui.blitSprite(sprite(maxRow() == 0 ? "scroller_disabled" : "scroller"),
                    panelX() + TRACK_X, panelY() + GRID_Y + (maxRow() == 0 ? 0 : Math.round(SCROLL_TRAVEL * row / (float) maxRow())), 12, 15);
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
        if (embedded()) renderBg(gui, tick, mx, my);
        else renderBackground(gui, mx, my, tick);
        if (individual()) {
            search.setX(panelX() + 66);
            search.setWidth(63);
            gui.fill(panelX() + 64, panelY() + 4, panelX() + 130, panelY() + 15, 0xff565656);
            search.render(gui, mx, my, tick);
        } else if (isSearch()) {
            search.setX(panelX() + 82);
            search.setWidth(80);
            search.render(gui, mx, my, tick);
        }
        int left = panelX(), top = panelY();
        boolean targetHover = false;
        if (multi) {
            targetHover = in(mx, my, left + 7, top + 3, 54, 13);
            var label = targetLabel();
            gui.fill(left + 7, top + 3, left + 61, top + 16, targetHover ? 0xffededed : 0xffd3d3d3);
            gui.drawString(font, font.plainSubstrByWidth(label.getString(), 45), left + 9, top + 6, 0x404040, false);
            gui.drawString(font, ">", left + 54, top + 6, 0x404040, false);
        }
        if (individual()) {
            gui.drawString(font, "<", left + 136, top + 6, stashPage > 0 ? 0xff303030 : 0xff888888, false);
            gui.drawString(font, Long.toString((long) stashPage + 1), left + 148, top + 6, 0xff303030, false);
            gui.drawString(font, ">", left + 178, top + 6, stashMore ? 0xff303030 : 0xff888888, false);
        } else renderFadedCatalogItems(gui, left, top);
        ItemStack hovered = ItemStack.EMPTY;
        BigInteger hoveredCount = null;
        StackKey hoveredStock = null;
        for (int i = 0; i < COLS * ROWS; i++) {
            int x = left + GRID_X + i % COLS * SLOT, y = top + GRID_Y + i / COLS * SLOT;
            var key = catalogEntry(i);
            boolean hit = in(mx, my, x - 1, y - 1, SLOT, SLOT);
            if (key != null) {
                var stack = key.stack(1);
                BigInteger count = individual() ? BigInteger.ONE : counts.getOrDefault(key, BigInteger.ZERO);
                if (individual()) {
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
                if (hit) { hovered = stack; hoveredCount = individual() ? null : count; hoveredStock = key; }
            }
            if (hit) renderSlotHighlight(gui, x, y, 0);
        }
        for (int i = 0; i < COLS; i++) {
            int x = left + GRID_X + i * SLOT, y = top + HOTBAR_Y;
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
            if (hoveredCount == null && (!multi || hoveredStock == null)) gui.renderTooltip(font, hovered, mx, my);
            else {
                var info = new ArrayList<>(getTooltipFromContainerItem(hovered));
                if (hoveredCount != null) info.add(Component.translatable("creative_backpack.stored", hoveredCount.toString()));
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
        if (hasReadOnly) tooltip.add(Component.translatable("creative_backpack.view.takeable", extractable.toString()));
    }

    private void renderFadedCatalogItems(GuiGraphics gui, int left, int top) {
        int x = left + GRID_X, y = top + GRID_Y;
        for (int i = 0; i < COLS * ROWS; i++) {
            var entry = catalogEntry(i);
            if (entry == null || counts.containsKey(entry)) continue;
            fadedItems.render(gui, x - 3, y - 3, COLS * SLOT + 6, ROWS * SLOT + 6, () -> {
                for (int cell = 0; cell < COLS * ROWS; cell++) {
                    var key = catalogEntry(cell);
                    if (key != null && !counts.containsKey(key)) {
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

    private int navigationX() { return panelX() + (embedded() ? 144 : panelWidth() + 2); }
    private int navigationY() { return panelY() + (embedded() ? panelHeight() + 1 : -21); }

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
        if (!in(mx, my, gx, gy, COLS * SLOT, ROWS * SLOT)) return null;
        int col = (int) (mx - gx) / SLOT, rowOnScreen = (int) (my - gy) / SLOT;
        var key = catalogEntry(rowOnScreen * COLS + col);
        if (key == null) return null;
        // Viewers may temporarily replace this screen and then restore the same instance.
        viewerTransitionUntil = Util.getMillis() + 500;
        return new BackpackRecipeFocus.Hit(key.stack(1), gx + col * SLOT, gy + rowOnScreen * SLOT, SLOT);
    }

    private StackKey catalogEntry(int cell) {
        int index = row * COLS + cell;
        return index >= items.size() ? null : items.get(index);
    }

    private boolean waitingForStock() { return Util.getMillis() < stockReplyDeadline; }

    private void sendStockAction(int kind, int slot, boolean right, ItemStack stack) {
        if (waitingForStock()) return;
        stockReplyDeadline = Util.getMillis() + 3000;
        send.accept(new Action(kind, session, slot, right, stack.copyWithCount(1)));
    }

    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (survival()) return super.mouseScrolled(mx, my, horizontal, vertical);
        if (in(mx, my, panelX(), panelY(), WIDTH, HEIGHT) && vertical != 0) {
            if (individual()) {
                if (!waitingForStock()) {
                    if (vertical > 0 && stashPage > 0) askStashPage(stashPage - 1);
                    if (vertical < 0 && stashMore && stashPage < Integer.MAX_VALUE) askStashPage(stashPage + 1);
                }
                return true;
            }
            row = Math.clamp(row + (vertical > 0 ? -1 : 1), 0, maxRow());
            return true;
        }
        return false;
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (minecraft.player == null || search == null) return false;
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
        if (survival()) return super.mouseClicked(mx, my, button);
        if (multi && button == 0 && in(mx, my, x + 7, y + 3, 54, 13)) {
            var targets = sources.entrySet().stream().filter(e -> e.getValue().insert()).map(Map.Entry::getKey).toList();
            if (!targets.isEmpty()) {
                int index = targets.get((targets.indexOf(destination) + 1) % targets.size());
                stockReplyDeadline = Util.getMillis() + 3000;
                send.accept(new Action(VIEW_SELECT, session, index, false, ItemStack.EMPTY));
            }
            return true;
        }
        if ((isSearch() || individual()) && search.mouseClicked(mx, my, button)) return true;
        if (button != 0 && button != 1) return false;
        if (individual() && button == 0 && in(mx, my, x + 132, y + 2, 58, 15)) {
            if (mx < x + 147 && stashPage > 0) askStashPage(stashPage - 1);
            if (mx >= x + 175 && stashMore && stashPage < Integer.MAX_VALUE) askStashPage(stashPage + 1);
            return true;
        }
        if (!individual() && current.canScroll() && in(mx, my, x + TRACK_X, y + GRID_Y, 14, 112)) {
            if (button == 0 && maxRow() > 0) {
                scrolling = true;
                scrollTo(my);
            }
            return true;
        }
        int gx = x + GRID_X - 1, gy = y + GRID_Y - 1;
        if (in(mx, my, gx, gy, COLS * SLOT, ROWS * SLOT)) {
            if (catalogDirty) rebuild(false);
            var cursor = activeMenu().getCarried();
            int i = ((int) (my - gy) / SLOT) * COLS + (int) (mx - gx) / SLOT;
            var key = catalogEntry(i);
            if (!cursor.isEmpty()) sendStockAction(DEPOSIT_CURSOR, 0, button == 1, cursor);
            else if (key != null && (individual() || counts.containsKey(key))) sendStockAction(PICK_UP, 0, button == 1, key.stack(1));
            return true;
        }
        if (in(mx, my, gx, y + HOTBAR_Y - 1, COLS * SLOT, SLOT)) {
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
        float progress = (float) (my - panelY() - GRID_Y - 7.5) / SCROLL_TRAVEL;
        row = Math.round(Math.clamp(progress, 0f, 1f) * maxRow());
    }

    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (navigationClick && button == 0) return true;
        if (!survival() && scrolling && button == 0) { scrollTo(my); return true; }
        return survival() && !waitingForStock() && super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        if (navigationClick && button == 0) { navigationClick = false; return true; }
        if (!survival() && scrolling && button == 0) { scrolling = false; return true; }
        return survival() && !waitingForStock() && super.mouseReleased(mx, my, button);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (survival()) {
            if (BackpackKey.OPEN_KEY.matches(key, scan) && !getRecipeBookComponent().isVisible()) {
                onClose();
                return true;
            }
            return !waitingForStock() && super.keyPressed(key, scan, modifiers);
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
        return survival() ? super.charTyped(c, modifiers) : searchFocused() && search.charTyped(c, modifiers);
    }
}
