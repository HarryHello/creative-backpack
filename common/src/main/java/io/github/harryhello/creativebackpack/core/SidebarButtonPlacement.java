package io.github.harryhello.creativebackpack.core;

import java.util.List;

/** Finds space inside the upper-right header, without covering any reserved rectangle. */
public final class SidebarButtonPlacement {
    private static final int INSET = 4, HEADER_HEIGHT = 26;
    private static final Size[] SIZES = {new Size(20, 18), new Size(14, 13)};
    private record Size(int width, int height) {}

    private SidebarButtonPlacement() {}

    public record Rect(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }

        public Rect grow(int amount) {
            return new Rect(x - amount, y - amount, width + 2 * amount, height + 2 * amount);
        }

        public boolean intersects(Rect other) {
            return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
        }
    }

    public static Rect find(Rect menu, Rect viewport, List<Rect> reserved) {
        int left = Math.max(menu.x() + menu.width() / 2, viewport.x() + INSET);
        int right = Math.min(menu.right() - INSET, viewport.right() - INSET);
        int top = Math.max(menu.y() + INSET, viewport.y() + INSET);
        int bottom = Math.min(menu.y() + HEADER_HEIGHT, Math.min(menu.bottom() - INSET, viewport.bottom() - INSET));
        for (var size : SIZES) {
            for (int y = top; y <= bottom - size.height(); y++) {
                candidate: for (int edge = right; edge - size.width() >= left; edge--) {
                    var slot = new Rect(edge - size.width(), y, size.width(), size.height());
                    for (var blocked : reserved) {
                        if (slot.intersects(blocked)) {
                            // Skip positions which still overlap this obstacle as we move left.
                            edge = Math.min(edge, blocked.x() + 1);
                            continue candidate;
                        }
                    }
                    return slot;
                }
            }
        }
        return null;
    }
}
