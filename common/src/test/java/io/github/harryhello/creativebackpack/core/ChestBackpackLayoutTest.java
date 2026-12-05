package io.github.harryhello.creativebackpack.core;

public final class ChestBackpackLayoutTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("chest backpack geometry");
    }

    public static void main(String[] args) {
        var roomy = ChestBackpackLayout.fit(683, 375, 125);
        check(roomy.rows() == 5 && roomy.tabHeight() == 28);
        var shortWindow = ChestBackpackLayout.fit(384, 240, 125);
        check(shortWindow.rows() == 1 && shortWindow.tabHeight() == 17);
        var singleChest = ChestBackpackLayout.fit(384, 240, 71);
        check(singleChest.rows() == 3 && singleChest.tabHeight() == 28);
        check(ChestBackpackLayout.fit(199, 240, 125) == null);
        check(ChestBackpackLayout.fit(384, 224, 125) == null);
        for (int height = 225; height < 600; height++) {
            var fit = ChestBackpackLayout.fit(384, height, 125);
            if (fit == null) continue;
            int bottom = fit.top() + 125 + 46 + fit.rows() * 18 + fit.tabHeight();
            check(fit.left() >= 4 && fit.top() - fit.tabHeight() >= 4 && bottom <= height - 4);
        }
        System.out.println("ChestBackpackLayout: full, compact, and bounded viewport checks passed");
    }
}
