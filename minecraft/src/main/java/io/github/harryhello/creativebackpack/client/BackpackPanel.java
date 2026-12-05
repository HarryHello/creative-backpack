package io.github.harryhello.creativebackpack.client;

import io.github.harryhello.creativebackpack.ContainerAccess;
import io.github.harryhello.creativebackpack.mixin.ContainerScreenLayout;
import io.github.harryhello.creativebackpack.mixin.BackpackChestSlotPosition;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.DispenserScreen;
import net.minecraft.client.gui.screens.inventory.HopperScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

/** Dock the catalog beside recipe-book menus, or into the lower half of a vanilla chest. */
public final class BackpackPanel {
    private static final int GAP = 5, MARGIN = 4, TAB_TOP = 28, TAB_BOTTOM = 28;
    private static AbstractContainerScreen<?> host;
    private static BackpackScreen catalog;
    private static long pendingUntil;
    private static float scale = 1;
    private static int x, y;
    private static int capturedButton = -1;
    private static final ResourceLocation CHEST = ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png");
    private static final ResourceLocation SHULKER = ResourceLocation.withDefaultNamespace("textures/gui/container/shulker_box.png");
    private static final ResourceLocation HOPPER = ResourceLocation.withDefaultNamespace("textures/gui/container/hopper.png");
    private static final ResourceLocation DISPENSER = ResourceLocation.withDefaultNamespace("textures/gui/container/dispenser.png");
    private static ChestState chest;

    private record SlotPosition(Slot slot, int x, int y) {
        void move(int x, int y) {
            var position = (BackpackChestSlotPosition) slot;
            position.creativeBackpack$slotX(x);
            position.creativeBackpack$slotY(y);
        }
        void restore() { move(x, y); }
    }

    private record ChestState(AbstractContainerScreen<?> screen, int width, int height,
                              List<SlotPosition> playerSlots, int upper) {
        void restore() {
            var layout = (ContainerScreenLayout) screen;
            layout.creativeBackpack$width(width);
            layout.creativeBackpack$height(height);
            for (var slot : playerSlots) slot.restore();
        }
    }

    private BackpackPanel() {}

    public static boolean supports(Screen screen) {
        var game = Minecraft.getInstance();
        return BackpackKey.connected() && game.player != null && game.gameMode != null
            && !(screen instanceof BackpackScreen)
            && screen instanceof AbstractContainerScreen<?> s && s.getMenu() == game.player.containerMenu
            && ContainerAccess.supports(s.getMenu());
    }

    private static boolean open(Screen screen) { return catalog != null && host == screen; }

    static void tick(Screen screen) {
        ClientBackpackGestures.tick(screen);
        if (screen == null) capturedButton = -1;
        if (host != null && (host != screen || !supports(screen))) close();
        if (catalog != null) catalog.tickPanel();
    }

    static void toggle(Screen screen) {
        if (!supports(screen)) return;
        if (open(screen)) {
            close();
            return;
        }
        if (host == screen && pendingUntil > Util.getMillis()) return;
        host = (AbstractContainerScreen<?>) screen;
        pendingUntil = Util.getMillis() + 2000;
        BackpackKey.send(new Action(OPEN_PANEL, 0, host.getMenu().containerId, 0, false, ItemStack.EMPTY));
    }

    private static RecipeBookComponent recipeBook(Screen screen) {
        return screen instanceof RecipeUpdateListener listener ? listener.getRecipeBookComponent() : null;
    }

    public static void beforeRecipeToggle(RecipeBookComponent recipe) {
        if (catalog != null && recipeBook(host) == recipe) close();
    }

    private static void close() {
        var prior = catalog;
        var oldHost = host;
        restoreChest();
        catalog = null;
        host = null;
        pendingUntil = 0;
        if (prior != null) {
            BackpackKey.send(new Action(CLOSE, prior.session(), 0, false, ItemStack.EMPTY));
            prior.disposePanel();
            var layout = (ContainerScreenLayout) oldHost;
            if (Minecraft.getInstance().screen == oldHost) {
                moveHost(oldHost, (oldHost.width - layout.creativeBackpack$width()) / 2);
                moveTop(oldHost, (oldHost.height - layout.creativeBackpack$height()) / 2);
            }
        }
    }

    static boolean accept(Stock packet) {
        var game = Minecraft.getInstance();
        var screen = game.screen;
        if (packet.kind() == SHOW_PANEL) {
            if (supports(screen)
                && packet.count().equals(Integer.toString(((AbstractContainerScreen<?>) screen).getMenu().containerId))) {
                close();
                host = (AbstractContainerScreen<?>) screen;
                var recipe = recipeBook(screen);
                if (recipe != null && recipe.isVisible()) {
                    recipe.toggleVisibility();
                    moveHost(host, recipe.updateScreenPosition(screen.width, ((ContainerScreenLayout) host).creativeBackpack$width()));
                }
                catalog = new BackpackScreen(game.player, packet.session(), BackpackKey::send, false, host);
                catalog.init(game, BackpackScreen.WIDTH, BackpackScreen.HEIGHT);
                prepare(screen);
            } else BackpackKey.send(new Action(CLOSE, packet.session(), 0, false, ItemStack.EMPTY));
            return true;
        }
        if (!open(screen) || catalog.session() != packet.session()) return false;
        if (packet.kind() == HIDE) close();
        else catalog.accept(packet);
        return true;
    }

    private static void moveHost(AbstractContainerScreen<?> screen, int next) {
        var layout = (ContainerScreenLayout) screen;
        int previous = layout.creativeBackpack$left();
        int delta = next - previous;
        if (delta == 0) return;
        int right = previous + layout.creativeBackpack$width();
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget widget && widget.getX() >= previous && widget.getX() < right)
                widget.setX(widget.getX() + delta);
        }
        layout.creativeBackpack$left(next);
    }

    private static void moveTop(AbstractContainerScreen<?> screen, int next) {
        var layout = (ContainerScreenLayout) screen;
        int previous = layout.creativeBackpack$top();
        if (next == previous) return;
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget widget && widget.getY() >= previous
                && widget.getY() < previous + layout.creativeBackpack$height())
                widget.setY(widget.getY() + next - previous);
        }
        layout.creativeBackpack$top(next);
    }

    private static void restoreChest() {
        if (chest == null) return;
        chest.restore();
        chest = null;
    }

    public static boolean combinedChest(Screen screen) { return open(screen) && chest != null && chest.screen() == screen; }

    private static ResourceLocation storageTexture(AbstractContainerScreen<?> screen) {
        Class<?> type = screen.getClass();
        if (type == ContainerScreen.class) return CHEST;
        if (type == ShulkerBoxScreen.class) return SHULKER;
        if (type == HopperScreen.class) return HOPPER;
        if (type == DispenserScreen.class) return DISPENSER;
        return null;
    }

    private static int storageUpper(AbstractContainerScreen<?> screen) {
        if (screen instanceof ContainerScreen container) return 17 + container.getMenu().getRowCount() * 18;
        var inventory = Minecraft.getInstance().player.getInventory();
        return screen.getMenu().slots.stream().filter(slot -> slot.container != inventory)
            .mapToInt(slot -> slot.y + 17).max().orElse(17);
    }

    private static boolean prepareChest(Screen screen) {
        var layout = (ContainerScreenLayout) host;
        int upper = chest == null ? storageUpper(host) : chest.upper();
        var geometry = io.github.harryhello.creativebackpack.core.ChestBackpackLayout.fit(screen.width, screen.height, upper);
        if (geometry == null) return false;
        if (chest == null) {
            var slots = new ArrayList<SlotPosition>();
            var inventory = Minecraft.getInstance().player.getInventory();
            for (var slot : host.getMenu().slots) {
                if (slot.container == inventory && slot.getContainerSlot() >= 0 && slot.getContainerSlot() < 36)
                    slots.add(new SlotPosition(slot, slot.x, slot.y));
            }
            if (slots.size() != 36) return false;
            chest = new ChestState(host, layout.creativeBackpack$width(), layout.creativeBackpack$height(), slots, upper);
        }
        catalog.chestLayout(upper, geometry.rows(), geometry.tabHeight());
        scale = 1;
        moveHost(host, geometry.left());
        moveTop(host, geometry.top());
        layout.creativeBackpack$width(BackpackScreen.WIDTH);
        layout.creativeBackpack$height(upper + catalog.catalogHeight());
        x = geometry.left();
        y = geometry.top() + upper;
        for (var slot : chest.playerSlots()) {
            int index = slot.slot().getContainerSlot();
            if (index < 9) slot.move(9 + 18 * index, upper + catalog.hotbarY());
            else slot.move(slot.x(), -10000);
        }
        return true;
    }

    // ChestScreen computes a fresh center in vanilla renderBg, ignoring its live left/top.
    public static boolean renderChestBackground(AbstractContainerScreen<?> screen, GuiGraphics gui, float tick, int mx, int my) {
        if (!open(screen)) return false;
        var texture = storageTexture(screen);
        if (texture == null) return false;
        var layout = (ContainerScreenLayout) screen;
        int left = layout.creativeBackpack$left(), top = layout.creativeBackpack$top();
        int upper = chest == null ? storageUpper(screen) : chest.upper();
        if (combinedChest(screen)) {
            int right = left + BackpackScreen.WIDTH;
            gui.blit(texture, left, top, 0, 0, 172, upper);
            gui.fill(left + 172, top, right - 4, top + upper + 3, 0xffc6c6c6);
            gui.blit(texture, right - 4, top, 172, 0, 4, upper);
            gui.fill(left, top + upper, right, top + upper + 3, 0xffc6c6c6);
            gui.fill(left, top + upper, left + 1, top + upper + 3, 0xff000000);
            gui.fill(left + 1, top + upper, left + 2, top + upper + 3, 0xffffffff);
            gui.fill(right - 1, top + upper, right, top + upper + 3, 0xff000000);
            gui.pose().pushPose();
            try {
                gui.pose().translate(x, y, 0);
                catalog.renderChestCatalogBackground(gui, tick, mx - x, my - y);
            } finally {
                gui.pose().popPose();
            }
        } else if (texture == CHEST) {
            gui.blit(texture, left, top, 0, 0, 176, upper);
            gui.blit(texture, left, top + upper, 0, 126, 176, 96);
        } else gui.blit(texture, left, top, 0, 0, layout.creativeBackpack$width(), layout.creativeBackpack$height());
        return true;
    }

    public static boolean renderChestLabels(AbstractContainerScreen<?> screen, GuiGraphics gui) {
        if (!combinedChest(screen)) return false;
        var layout = (ContainerScreenLayout) screen;
        gui.drawString(Minecraft.getInstance().font, screen.getTitle(),
            layout.creativeBackpack$titleX(), layout.creativeBackpack$titleY(), 0x404040, false);
        return true;
    }

    public static void prepareWithButton(Screen screen) {
        prepare(screen);
        if (screen instanceof AbstractContainerScreen<?> container)
            BackpackToggleButton.place(container, supports(screen));
    }

    private static void prepare(Screen screen) {
        if (!open(screen)) return;
        var recipe = recipeBook(host);
        // A resize or a different mod can restore recipe visibility without using its button.
        if (recipe != null && recipe.isVisible()) {
            recipe.toggleVisibility(); // closes this sidebar first, so only one ever stays open
            return;
        }
        if (storageTexture(host) != null && prepareChest(screen)) return;
        if (chest != null) {
            restoreChest();
            catalog.chestLayout(0, 5, 28);
            moveTop(host, (screen.height - ((ContainerScreenLayout) host).creativeBackpack$height()) / 2);
        }
        var layout = (ContainerScreenLayout) host;
        int menuWidth = layout.creativeBackpack$width();
        int menuHeight = layout.creativeBackpack$height();
        scale = Math.min(1f, Math.min(
            (screen.width - menuWidth - 2f * MARGIN - GAP) / BackpackScreen.WIDTH,
            (screen.height - 2f * MARGIN) / (BackpackScreen.HEIGHT + TAB_TOP + TAB_BOTTOM)));
        if (scale <= 0) {
            close();
            return;
        }
        int paneWidth = (int) Math.ceil(BackpackScreen.WIDTH * scale);
        x = (screen.width - paneWidth - GAP - menuWidth) / 2;
        int nextLeft = x + paneWidth + GAP;
        int aligned = layout.creativeBackpack$top() + (menuHeight - Math.round(BackpackScreen.HEIGHT * scale)) / 2;
        y = Math.clamp(aligned, (int) Math.ceil(TAB_TOP * scale),
            screen.height - (int) Math.ceil((BackpackScreen.HEIGHT + TAB_BOTTOM) * scale));
        moveHost(host, nextLeft);
    }

    public static void render(Screen screen, GuiGraphics gui, int mx, int my) {
        if (!open(screen) || !supports(screen)) return;
        var game = Minecraft.getInstance();
        gui.pose().pushPose();
        try {
            gui.pose().translate(x, y, 0);
            gui.pose().scale(scale, scale, 1);
            catalog.render(gui, (int) Math.floor(localX(mx)), (int) Math.floor(localY(my)), 0);
        } finally {
            gui.pose().popPose();
        }
        var cursor = ((AbstractContainerScreen<?>) screen).getMenu().getCarried();
        if (covers(mx, my) && !cursor.isEmpty()) {
            // Faded item compositing happens after the host renders its carried stack.
            gui.pose().pushPose();
            try {
                gui.pose().translate(0, 0, 300);
                gui.renderItem(cursor, mx - 8, my - 8);
                gui.renderItemDecorations(game.font, cursor, mx - 8, my - 8);
            } finally {
                gui.pose().popPose();
            }
        }
    }

    /** Optional sorter integrations should leave vanilla sorting alone unless this returns true. */
    public static boolean sortIndependent(Screen screen, double mouseX, double mouseY) {
        if (screen instanceof BackpackScreen backpack) return backpack.sortIndependentAt(mouseX, mouseY);
        return open(screen) && supports(screen) && catalog.sortIndependentAt(localX(mouseX), localY(mouseY));
    }

    static BackpackRecipeFocus.Hit recipeFocus(Screen screen, double mx, double my) {
        if (!open(screen) || !supports(screen)) return null;
        var hit = catalog.recipeFocus(localX(mx), localY(my));
        return hit == null ? null : new BackpackRecipeFocus.Hit(hit.stack(),
            x + (int) (hit.x() * scale), y + (int) (hit.y() * scale), Math.max(1, Math.round(hit.size() * scale)));
    }

    public static boolean key(Screen screen, Slot hovered, int key, int scan, int modifiers) {
        if (!supports(screen)) return false;
        if (open(screen) && catalog.searchFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                catalog.blurSearch();
                return true;
            }
            if (catalog.keyPressed(key, scan, modifiers)) return true;
            // Don't send letters/number-key swaps to the host while typing in the search.
            if (key >= GLFW.GLFW_KEY_SPACE && key <= GLFW.GLFW_KEY_GRAVE_ACCENT) return true;
        }
        if (screen.getFocused() != null && !(screen.getFocused() instanceof AbstractButton)) return false;
        if (BackpackKey.OPEN_KEY.matches(key, scan) || (open(screen) && key == GLFW.GLFW_KEY_ESCAPE)) {
            toggle(screen);
            return true;
        }
        if (!BackpackKey.STASH_KEY.matches(key, scan) || !BackpackKey.canTransfer()) return false;
        var game = Minecraft.getInstance();
        var menu = ((AbstractContainerScreen<?>) screen).getMenu();
        double mx = game.mouseHandler.xpos() * screen.width / game.getWindow().getScreenWidth();
        double my = game.mouseHandler.ypos() * screen.height / game.getWindow().getScreenHeight();
        if (open(screen) && covers(mx, my)) {
            catalog.stashAt(localX(mx), localY(my));
            return true;
        }
        // The loader's hovered slot comes from the previous render frame. Resolve again
        // against the live layout so a mouse move immediately followed by G cannot
        // target the catalog slot or the old hotbar position.
        return BackpackScreen.stashSlot(menu, open(screen) ? hostSlot(mx, my) : hovered,
            open(screen) ? catalog.session() : 0);
    }

    public static boolean mouse(Screen screen, double mx, double my, int button) {
        if (!supports(screen)) return false;
        if (!open(screen)) return false;
        if (BackpackKey.canTransfer() && ClientBackpackGestures.isPickButton(button)) {
            ItemStack hint = covers(mx, my) ? catalog.middleSource(localX(mx), localY(my)) : ItemStack.EMPTY;
            if (ClientBackpackGestures.begin(screen, catalog.session(), host.getMenu(), button, hint, hostSlot(mx, my)))
                return true;
        }
        if (!covers(mx, my)) {
            catalog.blurSearch();
            return false;
        }
        capturedButton = button;
        screen.setFocused(null);
        catalog.mouseClicked(localX(mx), localY(my), button);
        if (catalog.isChestInventoryTab()) close();
        return true;
    }

    public static boolean release(Screen screen, int button) {
        if (ClientBackpackGestures.release(screen, button)) return true;
        if (button != capturedButton) return false;
        capturedButton = -1;
        if (open(screen)) catalog.mouseReleased(0, 0, button);
        return true;
    }

    public static boolean drag(Screen screen, double mx, double my, int button, double dx, double dy) {
        if (!open(screen)) return false;
        if (ClientBackpackGestures.drag(screen, catalog.session(), button, hostSlot(mx, my))) return true;
        if (capturedButton != button) return false;
        catalog.mouseDragged(localX(mx), localY(my), button, dx / scale, dy / scale);
        return true;
    }

    private static Slot hostSlot(double mx, double my) {
        if (covers(mx, my)) return catalog.middleTarget(localX(mx), localY(my));
        var layout = (ContainerScreenLayout) host;
        return ClientBackpackGestures.slotAt(host.getMenu(),
            mx - layout.creativeBackpack$left(), my - layout.creativeBackpack$top());
    }

    public static boolean hasScrollView(Screen screen) {
        return BackpackKey.connected() && BackpackKey.canTransfer()
            && (screen instanceof BackpackScreen || open(screen) && supports(screen));
    }

    public static boolean scrollStacks(Screen screen, double mx, double my, boolean out) {
        return scrollStacks(screen, mx, my, out, false);
    }

    public static boolean scrollStacks(Screen screen, double mx, double my, boolean out, boolean matching) {
        if (!hasScrollView(screen)) return false;
        if (screen instanceof BackpackScreen book) return book.scrollStacks(mx, my, out, matching);
        if (covers(mx, my)) return catalog.scrollStacks(localX(mx), localY(my), out, matching);
        return catalog.scrollRealSlot(hostSlot(mx, my), out, matching);
    }

    public static boolean scroll(Screen screen, double mx, double my, double dx, double dy) {
        return open(screen) && covers(mx, my) && catalog.mouseScrolled(localX(mx), localY(my), dx, dy);
    }

    public static boolean type(Screen screen, char c, int modifiers) {
        return open(screen) && catalog.charTyped(c, modifiers);
    }

    private static double localX(double mx) { return (mx - x) / scale; }
    private static double localY(double my) { return (my - y) / scale; }
    private static boolean covers(double mx, double my) {
        if (chest != null) {
            double lx = localX(mx), ly = localY(my);
            boolean nativeHotbar = in(lx, ly, 8, catalog.hotbarY() - 1, 9 * 18, 18);
            return catalog.chestTabHit(lx, ly)
                || !nativeHotbar && in(lx, ly, 0, 0, BackpackScreen.WIDTH, catalog.catalogHeight());
        }
        return in(localX(mx), localY(my), 0, -TAB_TOP,
            BackpackScreen.WIDTH, BackpackScreen.HEIGHT + TAB_TOP + TAB_BOTTOM);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
