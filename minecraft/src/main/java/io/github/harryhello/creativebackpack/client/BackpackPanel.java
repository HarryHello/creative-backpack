package io.github.harryhello.creativebackpack.client;

import io.github.harryhello.creativebackpack.ContainerAccess;
import io.github.harryhello.creativebackpack.mixin.ContainerScreenLayout;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import org.lwjgl.glfw.GLFW;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

/** The creative-style catalog occupies the left recipe-book area of a live vanilla menu. */
public final class BackpackPanel {
    private static final int GAP = 5, MARGIN = 4, TAB_TOP = 28, TAB_BOTTOM = 24, BUTTON = 17;
    private static AbstractContainerScreen<?> host;
    private static BackpackScreen catalog;
    private static long pendingUntil;
    private static float scale = 1;
    private static int x, y, buttonX, buttonY;
    private static int capturedButton = -1;

    private BackpackPanel() {}

    public static boolean supports(Screen screen) {
        var game = Minecraft.getInstance();
        return BackpackKey.connected() && game.player != null && game.gameMode != null
            && game.gameMode.getPlayerMode() == GameType.SURVIVAL
            && !(screen instanceof BackpackScreen)
            && screen instanceof AbstractContainerScreen<?> s && s.getMenu() == game.player.containerMenu
            && ContainerAccess.supports(s.getMenu());
    }

    private static boolean open(Screen screen) { return catalog != null && host == screen; }

    static void tick(Screen screen) {
        if (screen == null) capturedButton = -1;
        if (host != null && (host != screen || !supports(screen))) close();
        if (catalog != null) catalog.tickPanel();
    }

    private static void toggle(Screen screen) {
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
        catalog = null;
        host = null;
        pendingUntil = 0;
        if (prior != null) {
            BackpackKey.send(new Action(CLOSE, prior.session(), 0, false, ItemStack.EMPTY));
            prior.disposePanel();
            var layout = (ContainerScreenLayout) oldHost;
            if (Minecraft.getInstance().screen == oldHost)
                moveHost(oldHost, (oldHost.width - layout.creativeBackpack$width()) / 2);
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

    public static void prepare(Screen screen) {
        if (!open(screen)) return;
        var recipe = recipeBook(host);
        // A resize or a different mod can restore recipe visibility without using its button.
        if (recipe != null && recipe.isVisible()) {
            recipe.toggleVisibility(); // closes this sidebar first, so only one ever stays open
            return;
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

    public static void render(Screen screen, GuiGraphics gui, int mx, int my, int left, int top, int menuWidth) {
        if (!supports(screen)) return;
        var game = Minecraft.getInstance();
        buttonX = Math.clamp(left + menuWidth + GAP, 0, Math.max(0, screen.width - BUTTON));
        buttonY = Math.clamp(top, 0, Math.max(0, screen.height - BUTTON));
        // When the pair fills the viewport, put the toggle in the menu's top-right border.
        if (buttonX < left + menuWidth) buttonY = Math.max(0, top - BUTTON - 1);
        if (open(screen)) {
            gui.pose().pushPose();
            try {
                gui.pose().translate(x, y, 0);
                gui.pose().scale(scale, scale, 1);
                catalog.render(gui, (int) Math.floor(localX(mx)), (int) Math.floor(localY(my)), 0);
            } finally {
                gui.pose().popPose();
            }
        }
        gui.fill(buttonX, buttonY, buttonX + BUTTON, buttonY + BUTTON,
            open(screen) ? 0xffa9a9a9 : 0xff6d6d6d);
        gui.renderItem(new ItemStack(Items.CHEST), buttonX, buttonY);
        var cursor = ((AbstractContainerScreen<?>) screen).getMenu().getCarried();
        if (open(screen) && covers(mx, my) && !cursor.isEmpty()) {
            // Faded item compositing happens after the host renders its carried stack.
            gui.pose().pushPose();
            try {
                gui.pose().translate(0, 0, 300);
                gui.renderItem(cursor, mx - 8, my - 8);
                gui.renderItemDecorations(game.font, cursor, mx - 8, my - 8);
            } finally {
                gui.pose().popPose();
            }
        } else if (cursor.isEmpty() && in(mx, my, buttonX, buttonY, BUTTON, BUTTON)) {
            gui.renderTooltip(game.font, Component.translatable("key.creative_backpack.open"), mx, my);
        }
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
        if (!BackpackKey.STASH_KEY.matches(key, scan) || hovered == null) return false;
        var game = Minecraft.getInstance();
        var menu = ((AbstractContainerScreen<?>) screen).getMenu();
        if (!ContainerAccess.canStash(game.player, menu, hovered)) return false;
        var stack = hovered.getItem();
        if (stack.isEmpty() || !menu.getCarried().isEmpty()) return false;
        double mx = game.mouseHandler.xpos() * screen.width / game.getWindow().getScreenWidth();
        double my = game.mouseHandler.ypos() * screen.height / game.getWindow().getScreenHeight();
        if (open(screen) && covers(mx, my)) return true;
        BackpackKey.send(new Action(STASH_SLOT, open(screen) ? catalog.session() : 0, menu.containerId,
            hovered.index, false, stack.copy()));
        return true;
    }

    public static boolean mouse(Screen screen, double mx, double my, int button) {
        if (!supports(screen)) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && in(mx, my, buttonX, buttonY, BUTTON, BUTTON)) {
            capturedButton = button;
            toggle(screen);
            return true;
        }
        if (!open(screen)) return false;
        if (!covers(mx, my)) {
            catalog.blurSearch();
            return false;
        }
        capturedButton = button;
        screen.setFocused(null);
        catalog.mouseClicked(localX(mx), localY(my), button);
        return true;
    }

    public static boolean release(Screen screen, int button) {
        if (button != capturedButton) return false;
        capturedButton = -1;
        if (open(screen)) catalog.mouseReleased(0, 0, button);
        return true;
    }

    public static boolean drag(Screen screen, double mx, double my, int button, double dx, double dy) {
        if (!open(screen) || capturedButton != button) return false;
        catalog.mouseDragged(localX(mx), localY(my), button, dx / scale, dy / scale);
        return true;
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
        return in(localX(mx), localY(my), 0, -TAB_TOP,
            BackpackScreen.WIDTH, BackpackScreen.HEIGHT + TAB_TOP + TAB_BOTTOM);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
