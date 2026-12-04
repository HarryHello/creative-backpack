package io.github.harryhello.creativebackpack;

import java.util.function.IntConsumer;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Server-side validation shared by single and multi-source backpack gestures. */
final class BackpackGestures {
    private BackpackGestures() {}

    static StackKey pickWorldKey(ServerPlayer player, ItemStack request) {
        if (request.isEmpty() || player.containerMenu != player.inventoryMenu
            || !player.inventoryMenu.getCarried().isEmpty() || player.isSpectator()) return null;
        // The client may propose a type, but neither the world position nor block data is trusted.
        var hit = player.pick(player.blockInteractionRange(), 1f, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) return null;
        var world = player.serverLevel();
        var pos = block.getBlockPos();
        if (!world.hasChunkAt(pos)) return null;
        var state = world.getBlockState(pos);
        if (state.isAir()) return null;
        var actual = state.getBlock().getCloneItemStack(world, pos, state);
        if (actual.isEmpty() || !ItemStack.isSameItemSameComponents(actual, request)
            || player.getInventory().findSlotMatchingItem(actual) >= 0) return null;
        return new StackKey(actual);
    }

    static IntConsumer prepareWorldDestination(ServerPlayer player, StackKey key) {
        var inventory = player.getInventory();
        int chosen = inventory.getSuitableHotbarSlot();
        var old = inventory.getItem(chosen);
        int room = old.isEmpty() ? -1 : inventory.getFreeSlot();
        if (!old.isEmpty() && room < 0) return null;
        return n -> {
            if (room >= 0) inventory.setItem(room, old);
            inventory.setItem(chosen, key.stack(n));
            inventory.selected = chosen;
            inventory.setChanged();
            player.inventoryMenu.broadcastChanges();
            player.connection.send(new ClientboundSetCarriedItemPacket(chosen));
        };
    }

    record Fill(Slot slot, ItemStack previous, int capacity) {
        void apply(StackKey key, int n) { slot.setByPlayer(key.stack(previous.getCount() + n)); }
    }

    static Fill prepareFill(ServerPlayer player, AbstractContainerMenu menu, BackpackPackets.Action action, StackKey key) {
        if (menu != player.containerMenu || !ContainerAccess.supports(menu) || menu.containerId != action.menuId()
            || action.slot() < 0 || action.slot() >= menu.slots.size()) return null;
        var slot = menu.getSlot(action.slot());
        var cursor = menu.getCarried();
        var stack = key.stack(1);
        if (!cursor.isEmpty() && !ItemStack.isSameItemSameComponents(cursor, stack)) return null;
        if (!slot.isActive() || !menu.canDragTo(slot) || !slot.mayPlace(stack) || !allowedSlot(menu, slot.index)) return null;
        var old = slot.getItem();
        if (!old.isEmpty() && !slot.mayPickup(player)) return null;
        int capacity = fillCapacity(old, stack, slot.getMaxStackSize(stack), key.individual());
        return capacity <= 0 ? null : new Fill(slot, old, capacity);
    }

    static int fillCapacity(ItemStack old, ItemStack stack, int slotLimit, boolean independent) {
        if (stack.isEmpty() || !old.isEmpty() && !ItemStack.isSameItemSameComponents(old, stack)) return 0;
        int limit = Math.min(stack.getMaxStackSize(), slotLimit);
        // Exact modified variants remain individual, even if their native type stacks.
        if (independent) limit = Math.min(limit, 1);
        return Math.max(0, limit - old.getCount());
    }

    private static boolean allowedSlot(AbstractContainerMenu menu, int i) {
        // Stay within vanilla inputs/storage slots. Added slots on a vanilla menu aren't implicitly allowed.
        if (menu instanceof InventoryMenu) return i >= 1 && i <= 4 || i >= 9 && i < 45;
        if (menu instanceof CraftingMenu) return i > 0 && i < 46;
        if (menu instanceof AbstractFurnaceMenu) return i != 2 && i < 39;
        if (menu instanceof ChestMenu chest) return i < chest.getRowCount() * 9 + 36;
        if (menu instanceof HopperMenu) return i < 41;
        if (menu instanceof DispenserMenu) return i < 45;
        return menu instanceof ShulkerBoxMenu && i < 63;
    }
}
