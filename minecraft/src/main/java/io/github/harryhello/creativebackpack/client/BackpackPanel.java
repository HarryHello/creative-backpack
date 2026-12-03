package io.github.harryhello.creativebackpack.client;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import io.github.harryhello.creativebackpack.ContainerAccess;
import io.github.harryhello.creativebackpack.core.StockCountLabel;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import org.lwjgl.glfw.GLFW;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

/** A stock-only side panel; the real container screen and its cursor stay active. */
public final class BackpackPanel {
    private static final int WIDTH = 106, HEIGHT = 111, COLS = 5, SLOT = 18;
    private static final List<Entry> items = new ArrayList<>();
    private record Entry(ItemStack stack, BigInteger count) {}
    private static Screen owner;
    private static long session, waitUntil, pendingUntil;
    private static boolean dirty, more;
    private static int page, x, y, buttonX, buttonY, capturedButton = -1;

    private BackpackPanel() {}

    public static boolean supports(Screen screen) {
        var game = Minecraft.getInstance();
        return BackpackKey.connected() && game.player != null && game.gameMode != null
            && game.gameMode.getPlayerMode() == GameType.SURVIVAL
            && !(screen instanceof BackpackScreen)
            && screen instanceof AbstractContainerScreen<?> s && s.getMenu() == game.player.containerMenu
            && ContainerAccess.supports(s.getMenu());
    }

    static void tick(Screen screen) {
        if (screen == null) capturedButton = -1;
        if (owner != null && (owner != screen || !supports(screen))) close();
        if (session != 0 && dirty && Util.getMillis() >= waitUntil) request(page);
    }

    private static void toggle(Screen screen) {
        if (!supports(screen)) return;
        if (owner == screen && session != 0) {
            close();
            return;
        }
        if (owner == screen && pendingUntil > Util.getMillis()) return;
        owner = screen;
        pendingUntil = Util.getMillis() + 2000;
        var menu = ((AbstractContainerScreen<?>) screen).getMenu();
        BackpackKey.send(new Action(OPEN_PANEL, 0, menu.containerId, 0, false, ItemStack.EMPTY));
    }

    private static void close() {
        if (session != 0) BackpackKey.send(new Action(CLOSE, session, 0, false, ItemStack.EMPTY));
        owner = null;
        session = 0;
        pendingUntil = waitUntil = 0;
        dirty = more = false;
        items.clear();
    }

    static boolean accept(Stock packet) {
        var screen = Minecraft.getInstance().screen;
        if (packet.kind() == SHOW_PANEL) {
            if (supports(screen)
                && packet.count().equals(Integer.toString(((AbstractContainerScreen<?>) screen).getMenu().containerId))) {
                owner = screen;
                session = packet.session();
                pendingUntil = 0;
                request(0);
            } else BackpackKey.send(new Action(CLOSE, packet.session(), 0, false, ItemStack.EMPTY));
            return true;
        }
        if (session == 0 || session != packet.session() || screen != owner) return false;
        switch (packet.kind()) {
            case HIDE -> close();
            case PAGE_START -> items.clear();
            case PAGE_ITEM -> items.add(new Entry(packet.stack(), new BigInteger(packet.count())));
            case PAGE_END -> {
                more = packet.response(); waitUntil = 0;
                if (items.isEmpty() && page > 0) request(page - 1);
            }
            case PAGE_CHANGED -> {
                if (packet.response()) waitUntil = 0;
                dirty = true;
            }
            default -> { return false; }
        }
        return true;
    }

    private static void request(int targetPage) {
        page = Math.max(0, targetPage);
        dirty = false;
        waitUntil = Util.getMillis() + 3000;
        BackpackKey.send(new Action(PANEL_PAGE, session, page, false, ItemStack.EMPTY));
    }

    public static void render(Screen screen, GuiGraphics gui, int mx, int my, int left, int top, int menuWidth) {
        if (!supports(screen)) return;
        var game = Minecraft.getInstance();
        int right = left + menuWidth + 4;
        x = right + WIDTH <= screen.width ? right : left >= WIDTH + 4 ? left - WIDTH - 4 : Math.max(0, screen.width - WIDTH);
        y = Math.clamp(top, 0, Math.max(0, screen.height - HEIGHT));
        buttonX = Math.clamp(right, 0, Math.max(0, screen.width - 17));
        buttonY = y;
        gui.pose().pushPose();
        try {
            gui.pose().translate(0, 0, 450);
            if (owner == screen && session != 0) {
                gui.fill(x, y, x + WIDTH, y + HEIGHT, 0xff202020);
                gui.fill(x + 2, y + 2, x + WIDTH - 2, y + HEIGHT - 2, 0xffc6c6c6);
                gui.drawString(game.font, Component.translatable("creative_backpack.title"), x + 6, y + 5, 0xff303030, false);
                Entry hovered = null;
                for (int i = 0; i < 20; i++) {
                    int sx = x + 8 + i % COLS * SLOT, sy = y + 18 + i / COLS * SLOT;
                    gui.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xff8b8b8b);
                    if (i < items.size()) {
                        var entry = items.get(i);
                        gui.renderItem(entry.stack(), sx, sy);
                        if (entry.count().compareTo(BigInteger.ONE) > 0) {
                            String text = StockCountLabel.format(entry.count());
                            float scale = Math.min(1f, 16f / (game.font.width(text) + 1));
                            gui.pose().pushPose();
                            gui.pose().translate(sx + 17, sy + 17, 200);
                            gui.pose().scale(scale, scale, 1);
                            gui.drawString(game.font, text, -game.font.width(text), -game.font.lineHeight, 0xffffffff);
                            gui.pose().popPose();
                        }
                        if (in(mx, my, sx - 1, sy - 1, 18, 18)) hovered = entry;
                    }
                }
                gui.drawString(game.font, "<", x + 8, y + 96, page > 0 ? 0xff202020 : 0xff848484, false);
                gui.drawCenteredString(game.font, Long.toString((long) page + 1), x + WIDTH / 2, y + 96, 0xff202020);
                gui.drawString(game.font, ">", x + WIDTH - 14, y + 96, more ? 0xff202020 : 0xff848484, false);
                gui.drawString(game.font, "×", x + WIDTH - 12, y + 4, 0xff202020, false);
                var cursor = ((AbstractContainerScreen<?>) screen).getMenu().getCarried();
                if (!cursor.isEmpty() && in(mx, my, x, y, WIDTH, HEIGHT)) {
                    gui.pose().pushPose();
                    gui.pose().translate(0, 0, 250);
                    gui.renderItem(cursor, mx - 8, my - 8);
                    gui.renderItemDecorations(game.font, cursor, mx - 8, my - 8);
                    gui.pose().popPose();
                } else if (hovered != null) {
                    var lines = new ArrayList<>(Screen.getTooltipFromItem(game, hovered.stack()));
                    lines.add(Component.translatable("creative_backpack.stored", hovered.count().toString()));
                    gui.renderTooltip(game.font, lines, hovered.stack().getTooltipImage(), mx, my);
                }
            } else {
                gui.fill(buttonX, buttonY, buttonX + 17, buttonY + 17, 0xff6d6d6d);
                gui.renderItem(new ItemStack(Items.CHEST), buttonX, buttonY);
                if (in(mx, my, buttonX, buttonY, 17, 17))
                    gui.renderTooltip(game.font, Component.translatable("key.creative_backpack.open"), mx, my);
            }
        } finally {
            gui.pose().popPose();
        }
    }

    static BackpackRecipeFocus.Hit recipeFocus(Screen screen, double mx, double my) {
        if (owner != screen || session == 0 || !supports(screen)
            || !((AbstractContainerScreen<?>) screen).getMenu().getCarried().isEmpty()) return null;
        int gx = x + 7, gy = y + 17;
        if (!in(mx, my, gx, gy, COLS * SLOT, 4 * SLOT)) return null;
        int col = (int) (mx - gx) / SLOT, row = (int) (my - gy) / SLOT;
        int index = row * COLS + col;
        return index >= items.size() ? null : new BackpackRecipeFocus.Hit(items.get(index).stack().copyWithCount(1),
            gx + col * SLOT, gy + row * SLOT, SLOT);
    }

    public static boolean key(Screen screen, Slot hovered, int key, int scan) {
        if (!supports(screen) || (screen.getFocused() != null && !(screen.getFocused() instanceof AbstractButton))) return false;
        if (BackpackKey.OPEN_KEY.matches(key, scan)) {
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
        if (session != 0 && in(mx, my, x, y, WIDTH, HEIGHT)) return true;
        BackpackKey.send(new Action(STASH_SLOT, owner == screen ? session : 0, menu.containerId,
            hovered.index, false, stack.copy()));
        return true;
    }

    public static boolean mouse(Screen screen, double mx, double my, int button) {
        if (!supports(screen)) return false;
        if (owner != screen || session == 0) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && in(mx, my, buttonX, buttonY, 17, 17)) {
                capturedButton = button;
                toggle(screen);
                return true;
            }
            return false;
        }
        if (!in(mx, my, x, y, WIDTH, HEIGHT)) return false;
        capturedButton = button;
        if (button == 0 && in(mx, my, x + WIDTH - 16, y, 16, 16)) {
            close();
            return true;
        }
        if (Util.getMillis() < waitUntil || (button != 0 && button != 1)) return true;
        if (button == 0 && my >= y + 93) {
            if (mx < x + 24 && page > 0) request(page - 1);
            if (mx >= x + WIDTH - 24 && more && page < Integer.MAX_VALUE) request(page + 1);
            return true;
        }
        if (in(mx, my, x + 7, y + 17, COLS * SLOT, 4 * SLOT)) {
            var menu = ((AbstractContainerScreen<?>) screen).getMenu();
            var cursor = menu.getCarried();
            int cell = (int) (my - y - 17) / SLOT * COLS + (int) (mx - x - 7) / SLOT;
            if (!cursor.isEmpty() || cell < items.size()) {
                var stack = cursor.isEmpty() ? items.get(cell).stack() : cursor;
                waitUntil = Util.getMillis() + 3000;
                BackpackKey.send(new Action(cursor.isEmpty() ? PICK_UP : DEPOSIT_CURSOR, session, 0, button == 1, stack.copyWithCount(1)));
            }
        }
        return true;
    }

    public static boolean release(Screen screen, int button) {
        if (button != capturedButton) return false;
        capturedButton = -1;
        return true;
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
