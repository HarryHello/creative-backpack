package io.github.harryhello.creativebackpack.core;

import java.util.List;
import io.github.harryhello.creativebackpack.core.SidebarButtonPlacement.Rect;

public final class SidebarButtonPlacementTest {
    private static final Rect VIEWPORT = new Rect(0, 0, 430, 250);
    private static final Rect MENU = new Rect(110, 36, 176, 166);
    private static final Rect DEFAULT = new Rect(264, 40, 18, 18);

    public static void main(String[] args) {
        check(DEFAULT.equals(SidebarButtonPlacement.find(MENU, VIEWPORT, List.of())), "inside the upper-right corner");
        var otherButton = DEFAULT.grow(2);
        check(new Rect(244, 40, 18, 18).equals(SidebarButtonPlacement.find(MENU, VIEWPORT, List.of(otherButton))),
            "step left of a registered button with a gap");
        var slotRow = new Rect(116, 53, 164, 18);
        check(new Rect(269, 40, 13, 13).equals(SidebarButtonPlacement.find(MENU, VIEWPORT, List.of(slotRow))),
            "compact button stays above the first chest slot row");
        var occupied = new Rect(195, 35, 92, 40);
        check(SidebarButtonPlacement.find(MENU, VIEWPORT, List.of(occupied)) == null, "fall back to the hotkey if the header is occupied");
        var rightShifted = new Rect(230, 36, 176, 166);
        check(new Rect(384, 40, 18, 18).equals(SidebarButtonPlacement.find(rightShifted, VIEWPORT, List.of())),
            "button follows the relocated host");
        var narrow = new Rect(0, 0, 392, 250);
        check(new Rect(370, 40, 18, 18).equals(SidebarButtonPlacement.find(rightShifted, narrow, List.of())),
            "visible part of a clipped menu bounds the button");
        System.out.println("SidebarButtonPlacement: 6 checks passed");
    }

    private static void check(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }
}
