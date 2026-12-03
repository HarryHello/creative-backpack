package io.github.harryhello.creativebackpack.client;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import io.github.harryhello.creativebackpack.StackKey;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackScreen extends Screen {
    private static final int COLS = 9, ROWS = 5, SLOT = 18, PAGESIZE = 6, WIDTH = 195, HEIGHT = 229;
    private final Consumer<Action> send;
    private final Map<StackKey, BigInteger> counts = new LinkedHashMap<>();
    private List<CreativeModeTab> tabs = List.of();
    private List<StackKey> items = List.of();
    private EditBox search;
    private int tab, tabPage, row;
    private int left, top;
    private boolean catalogDirty;
    private static final String VANILLA_SPRITES = "container/creative_inventory/";
    private static final ResourceLocation VANILLA_BACKGROUND =
        ResourceLocation.withDefaultNamespace("textures/gui/container/creative_inventory/tab_items.png");

    public BackpackScreen(Consumer<Action> send) {
        super(Component.translatable("creative_backpack.title"));
        this.send = send;
    }

    @Override protected void init() {
        if (minecraft.player == null || minecraft.level == null) return;
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        CreativeModeTabs.tryRebuildTabContents(minecraft.level.enabledFeatures(), false, minecraft.level.registryAccess());
        tabs = CreativeModeTabs.tabs().stream()
            .filter(group -> group.getType() == CreativeModeTab.Type.CATEGORY).toList();
        String previous = search == null ? "" : search.getValue();
        search = addRenderableWidget(new EditBox(font, left + 10, top + 12, 175, 16, Component.translatable("creative_backpack.search")));
        search.setMaxLength(80);
        search.setHint(Component.translatable("creative_backpack.search"));
        search.setResponder(ignored -> rebuild(true));
        search.setValue(previous);
        rebuild(false);
    }

    @Override public boolean isPauseScreen() { return false; }

    public void accept(Stock message) {
        if (message.stack().isEmpty()) {
            catalogDirty |= !counts.isEmpty();
            counts.clear();
        } else {
            var key = new StackKey(message.stack());
            var count = new BigInteger(message.count());
            if (count.signum() > 0) catalogDirty |= counts.put(key, count) == null;
            else catalogDirty |= counts.remove(key) != null;
        }
    }

    private void rebuild(boolean resetScroll) {
        catalogDirty = false;
        var query = search.getValue().strip().toLowerCase(Locale.ROOT);
        var index = new LinkedHashMap<StackKey, Boolean>();
        if (!query.isEmpty() || tab == 0 || tabs.isEmpty()) {
            // Include stacks from actual creative tabs (e.g. potion variants) and items that
            // aren't visible in any tab. Preserve catalog order and filter unavailable items.
            for (var group : tabs) for (var stack : group.getDisplayItems()) add(index, stack, query);
            for (var item : BuiltInRegistries.ITEM) {
                if (item.isEnabled(minecraft.level.enabledFeatures())) add(index, item.getDefaultInstance(), query);
            }
            counts.keySet().forEach(key -> add(index, key.stack(1), query));
        } else {
            var tabStacks = tabs.get(Math.min(tab - 1, tabs.size() - 1)).getDisplayItems();
            var ids = new java.util.HashSet<net.minecraft.world.item.Item>();
            for (var stack : tabStacks) {
                ids.add(stack.getItem());
                add(index, stack, "");
            }
            counts.keySet().stream().filter(key -> ids.contains(key.stack(1).getItem()))
                .forEach(key -> index.putIfAbsent(key, true));
        }
        items = new ArrayList<>(index.keySet());
        row = resetScroll ? 0 : Math.min(row, maxRow());
    }

    private static void add(Map<StackKey, Boolean> index, ItemStack stack, String query) {
        if (stack.isEmpty()) return;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (query.isEmpty() || id.contains(query) || stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(query))
            index.putIfAbsent(new StackKey(stack), true);
    }

    private int maxRow() { return Math.max(0, (items.size() + COLS - 1) / COLS - ROWS); }
    private int maxTabPage() { return tabs.size() / PAGESIZE; }
    private boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override public void render(GuiGraphics gui, int mx, int my, float tick) {
        if (minecraft.player == null || search == null) return;
        if (catalogDirty) rebuild(false);
        // The vanilla blur affects everything drawn so far, so render it before the catalog.
        renderBackground(gui, mx, my, tick);
        gui.fill(left - 1, top - 1, left + WIDTH + 1, top + HEIGHT + 1, 0xff282828);
        gui.fill(left, top, left + WIDTH, top + HEIGHT, 0xffc6c6c6);
        ResourceLocation texture = tab > 0 && tab <= tabs.size()
            ? tabs.get(tab - 1).getBackgroundTexture() : VANILLA_BACKGROUND;
        gui.blit(texture, left, top + 17, 0, 0, WIDTH, 111);
        ItemStack hovered = ItemStack.EMPTY;
        BigInteger hoveredCount = null;
        for (int p = 0; p < PAGESIZE; p++) {
            int i = tabPage * PAGESIZE + p;
            if (i > tabs.size()) break;
            int x = left + 10 + 24 * p, y = top - 22;
            gui.blitSprite(ResourceLocation.withDefaultNamespace(VANILLA_SPRITES + "tab_top_"
                + (i == tab ? "selected_" : "unselected_") + (p + 1)), x, y, 24, 22);
            if (i == 0) gui.drawString(font, "*", x + 9, y + 6, 0xffffffff);
            else gui.renderItem(tabs.get(i - 1).getIconItem(), x + 4, y + 4);
        }
        gui.drawString(font, "<", left + 172, top - 14, 0xffffffff);
        gui.drawString(font, ">", left + 184, top - 14, 0xffffffff);
        for (int i = 0; i < COLS * ROWS; i++) {
            int x = left + 10 + (i % COLS) * SLOT, y = top + 35 + (i / COLS) * SLOT;
            slot(gui, x, y, 0xff969696);
            int index = row * COLS + i;
            if (index >= items.size()) continue;
            var key = items.get(index);
            var stack = key.stack(1);
            BigInteger n = counts.getOrDefault(key, BigInteger.ZERO);
            gui.renderItem(stack, x + 1, y + 1);
            if (n.signum() == 0) {
                // Blend the icon with the slot color without changing item model render types.
                gui.flush();
                gui.pose().pushPose();
                gui.pose().translate(0f, 0f, 220f);
                gui.fill(x + 1, y + 1, x + 17, y + 17, 0x88969696);
                gui.pose().popPose();
            } else {
                String number = compact(n);
                gui.pose().pushPose();
                gui.pose().translate(0f, 0f, 220f);
                gui.drawString(font, number, x + 17 - font.width(number), y + 10, 0xffffffff);
                gui.pose().popPose();
            }
            if (in(mx, my, x, y, SLOT, SLOT)) { hovered = stack; hoveredCount = n; }
        }
        int handle = top + 35 + (maxRow() == 0 ? 0 : Math.round(75f * row / maxRow()));
        gui.blitSprite(ResourceLocation.withDefaultNamespace(VANILLA_SPRITES
            + (maxRow() == 0 ? "scroller_disabled" : "scroller")), left + 176, handle, 12, 15);
        gui.drawString(font, Component.translatable("creative_backpack.inventory"), left + 10, top + 136, 0xff404040, false);
        for (int i = 0; i < 36; i++) {
            int x = left + 10 + (i % COLS) * SLOT, y = top + 149 + (i / COLS) * SLOT + (i >= 27 ? 4 : 0);
            slot(gui, x, y, 0xff939393);
            var stack = minecraft.player.getInventory().getItem(inventorySlot(i));
            if (!stack.isEmpty()) {
                gui.renderItem(stack, x + 1, y + 1);
                gui.renderItemDecorations(font, stack, x + 1, y + 1);
                if (in(mx, my, x, y, SLOT, SLOT)) { hovered = stack; hoveredCount = null; }
            }
        }
        // Screen.render would apply the background a second time before rendering widgets.
        search.render(gui, mx, my, tick);
        if (!hovered.isEmpty()) {
            if (hoveredCount == null) gui.renderTooltip(font, hovered, mx, my);
            else gui.renderComponentTooltip(font, List.of(hovered.getHoverName(),
                Component.translatable("creative_backpack.stored", hoveredCount.toString())), mx, my);
        } else if (in(mx, my, left + 10, top - 22, PAGESIZE * 24, 22)) {
            int i = tabPage * PAGESIZE + (mx - left - 10) / 24;
            if (i == 0) gui.renderTooltip(font, Component.translatable("creative_backpack.all"), mx, my);
            else if (i <= tabs.size()) gui.renderTooltip(font, tabs.get(i - 1).getDisplayName(), mx, my);
        }
    }

    private static void slot(GuiGraphics gui, int x, int y, int fill) {
        gui.fill(x, y, x + 18, y + 18, 0xff5b5b5b);
        gui.fill(x + 1, y + 1, x + 18, y + 18, 0xffffffff);
        gui.fill(x + 1, y + 1, x + 17, y + 17, fill);
    }

    private static String compact(BigInteger number) {
        String digits = number.toString();
        if (digits.length() <= 3) return digits;
        int tier = (digits.length() - 1) / 3;
        String suffix = switch (tier) { case 1 -> "k"; case 2 -> "M"; case 3 -> "B"; case 4 -> "T"; default -> null; };
        return suffix != null ? digits.substring(0, digits.length() - 3 * tier) + suffix : "1e" + (digits.length() - 1);
    }

    private static int inventorySlot(int cell) { return cell >= 27 ? cell - 27 : cell + 9; }

    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (in(mx, my, left + 10, top + 35, 178, 90) && vertical != 0) {
            row = Math.clamp(row + (vertical > 0 ? -1 : 1), 0, maxRow());
            return true;
        }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (minecraft.player == null || search == null) return false;
        if (in(mx, my, left + 171, top - 19, 24, 19)) {
            tabPage = Math.clamp(tabPage + (mx < left + 182 ? -1 : 1), 0, maxTabPage());
            return true;
        }
        if (in(mx, my, left + 10, top - 22, PAGESIZE * 24, 22)) {
            int i = tabPage * PAGESIZE + (int) (mx - left - 10) / 24;
            if (i <= tabs.size()) { tab = i; search.setValue(""); rebuild(true); }
            return true;
        }
        if (button == 0 || button == 1) {
            if (in(mx, my, left + 177, top + 35, 11, 90)) {
                row = Math.clamp((int) ((my - top - 35) * (maxRow() + 1) / 90), 0, maxRow());
                return true;
            }
            if (in(mx, my, left + 10, top + 35, COLS * SLOT, ROWS * SLOT)) {
                int i = row * COLS + ((int) (my - top - 35) / SLOT) * COLS + (int) (mx - left - 10) / SLOT;
                if (i < items.size() && counts.containsKey(items.get(i)))
                    send.accept(new Action(WITHDRAW, 0, button == 1, items.get(i).stack(1)));
                return true;
            }
            for (int i = 0; i < 36; i++) {
                int x = left + 10 + (i % COLS) * SLOT, y = top + 149 + (i / COLS) * SLOT + (i >= 27 ? 4 : 0);
                if (!in(mx, my, x, y, SLOT, SLOT)) continue;
                int slot = inventorySlot(i);
                var stack = minecraft.player.getInventory().getItem(slot);
                if (!stack.isEmpty()) send.accept(new Action(DEPOSIT, slot, button == 1, stack.copyWithCount(1)));
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }
}
