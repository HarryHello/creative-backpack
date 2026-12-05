package io.github.harryhello.creativebackpack.client;

import java.util.HashSet;
import java.util.Set;
import io.github.harryhello.creativebackpack.BackpackPackets.Action;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

/** One compatible fill request per real slot visited by an actual Pick Block mouse drag. */
public final class ClientBackpackGestures {
    private static Drag drag;

    private record Drag(Screen screen, long session, AbstractContainerMenu menu, int button, ItemStack key,
                        Set<Integer> visited) {}

    private ClientBackpackGestures() {}

    static boolean isPickButton(int button) { return Minecraft.getInstance().options.keyPickItem.matchesMouse(button); }

    static boolean begin(Screen screen, long session, AbstractContainerMenu menu, int button,
                         ItemStack catalog, Slot target) {
        if (session == 0 || !isPickButton(button)) return false;
        var carried = menu.getCarried();
        var sample = !carried.isEmpty() ? carried : !catalog.isEmpty() ? catalog
            : target == null ? ItemStack.EMPTY : target.getItem();
        if (sample.isEmpty()) return false;
        drag = new Drag(screen, session, menu, button, sample.copyWithCount(1), new HashSet<>());
        return true;
    }

    static boolean drag(Screen screen, long session, int button, Slot slot) {
        var current = drag;
        if (current == null || current.screen() != screen || current.session() != session
            || button != current.button()) return false;
        if (slot != null && current.visited().add(slot.index)) {
            BackpackKey.send(new Action(FILL_SLOT, session, current.menu().containerId, slot.index, false, current.key()));
        }
        return true;
    }

    static boolean release(Screen screen, int button) {
        if (drag == null || drag.screen() != screen || drag.button() != button) return false;
        drag = null;
        return true;
    }

    static void tick(Screen screen) {
        if (drag != null && drag.screen() != screen) drag = null;
    }

    static Slot slotAt(AbstractContainerMenu menu, double x, double y) {
        for (var slot : menu.slots) {
            if (slot.isActive() && x >= slot.x - 1 && x < slot.x + 17 && y >= slot.y - 1 && y < slot.y + 17) return slot;
        }
        return null;
    }

    public static void worldPick(Minecraft game) {
        if (!BackpackKey.connected() || game.screen != null || game.player == null || game.gameMode == null
            || game.gameMode.getPlayerMode() != GameType.SURVIVAL || game.level == null
            || !(game.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        var pos = hit.getBlockPos();
        var state = game.level.getBlockState(pos);
        if (state.isAir()) return;
        var stack = state.getBlock().getCloneItemStack(game.level, pos, state);
        if (!stack.isEmpty() && game.player.getInventory().findSlotMatchingItem(stack) < 0)
            BackpackKey.send(new Action(WORLD_PICK, 0, 0, false, stack.copyWithCount(1)));
    }
}
