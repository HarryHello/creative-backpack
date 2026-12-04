package io.github.harryhello.creativebackpack.core;

/** Fit native chest cells + a scrollable backpack into the viewport without resizing clickable slots. */
public record ChestBackpackLayout(int left, int top, int rows, int tabHeight) {
    private static final int WIDTH = 195, MARGIN = 4, BASE = 46, ROW = 18;

    public static ChestBackpackLayout fit(int width, int height, int chestHeight) {
        if (width < WIDTH + 2 * MARGIN) return null;
        // Reduce visible catalog rows first. Only use compact tabs if the normally sized tabs
        // would leave no catalog row, as on a large chest at a high GUI scale.
        for (int tabs : new int[] {28, 17}) {
            int rows = Math.min(5, (height - chestHeight - BASE - 2 * (MARGIN + tabs)) / ROW);
            if (rows < 1) continue;
            int heightUsed = chestHeight + BASE + rows * ROW;
            return new ChestBackpackLayout((width - WIDTH) / 2, (height - heightUsed) / 2, rows, tabs);
        }
        return null;
    }
}
