package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.TreeMap;
import io.github.harryhello.creativebackpack.core.BackpackInventory;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.recipebook.PlaceRecipe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;

/** Commit only after the entire vanilla-aligned placement has a plan. */
public final class BackpackRecipes {
    private static final BigInteger BUDGET_CAP = BigInteger.valueOf(9 * 64);
    private record Target(Slot slot, ItemStack stack) {}
    private BackpackRecipes() {}

    public static boolean hasEmptyInputs(RecipeBookMenu<?, ?> menu) {
        if (!ContainerAccess.supports(menu)) return false;
        for (int i = 0; i < menu.getSize(); i++) {
            if (i == menu.getResultSlotIndex() || !menu.shouldMoveToInventory(i)) continue;
            if (!menu.getSlot(i).getItem().isEmpty()) return false;
        }
        return true;
    }

    static TreeMap<Integer, Integer> materialBudget(BackpackInventory<StackKey> bag) {
        var result = new TreeMap<Integer, Integer>();
        for (var entry : bag.orderedEntries()) {
            if (entry.getKey().individual()) continue;
            int rawId = StackedContents.getStackingIndex(entry.getKey().stack(1));
            if (rawId > 0) result.put(rawId, entry.getValue().min(BUDGET_CAP).intValueExact());
        }
        return result;
    }

    static void addBudget(StackedContents available, java.util.Map<Integer, Integer> budget) {
        budget.forEach((id, amount) -> {
            int key = id;
            available.contents.put(key, available.contents.get(key) + amount);
        });
    }

    public static boolean tryPlace(ServerPlayer player, RecipeBookMenu<?, ?> menu, RecipeHolder<?> recipe, boolean craftAll) {
        if (recipe == null || recipe.value().isSpecial() || !player.getRecipeBook().contains(recipe)
            || !hasEmptyInputs(menu) || !menu.getCarried().isEmpty() || !recipe.value().canCraftInDimensions(
                menu.getGridWidth(), menu.getGridHeight()) || !appropriateRecipe(menu, recipe)) return false;
        var access = BackpackServer.recipeAccess(player, menu);
        if (access == null || !BackpackServer.recipeSourceWasShown(player, menu, access.id())) return false;
        var inventory = player.getInventory();
        var vanilla = new StackedContents();
        inventory.fillStackedContents(vanilla);
        if (!craftAll && vanilla.canCraft(recipe.value(), null)) return false; // keep vanilla behavior when enough is at hand.

        var available = new StackedContents();
        var atHand = new HashMap<Integer, Integer>();
        for (int i = 0; i < 36; i++) {
            var stack = inventory.getItem(i);
            if (stack.isEmpty() || new StackKey(stack).individual()) continue;
            atHand.merge(StackedContents.getStackingIndex(stack), stack.getCount(), Integer::sum);
            available.accountStack(stack);
        }
        var bag = access.data().ledger();
        addBudget(available, materialBudget(bag));
        var selected = new IntArrayList();
        int batches = craftAll ? available.getBiggestCraftableStack(recipe, 64, null) : 1;
        if (batches <= 0 || !available.canCraft(recipe.value(), selected, batches)) return false;
        for (int raw : selected) if (raw != 0) batches = Math.min(batches,
            StackedContents.fromStackingIndex(raw).getMaxStackSize());
        if (batches <= 0 || (craftAll && vanilla.canCraft(recipe.value(), null, batches))) return false;

        var targets = new ArrayList<Target>();
        PlaceRecipe<Integer> planner = (raw, slotId, amount, x, y) -> {
            if (raw != 0) targets.add(new Target(menu.getSlot(slotId), StackedContents.fromStackingIndex(raw).copyWithCount(amount)));
        };
        planner.placeRecipe(menu.getGridWidth(), menu.getGridHeight(), menu.getResultSlotIndex(),
            recipe, selected.iterator(), batches);
        if (targets.isEmpty() || targets.size() != selected.intStream().filter(id -> id != 0).count()) return false;
        var needed = new HashMap<Integer, Integer>();
        for (var target : targets) {
            if (!target.slot().getItem().isEmpty() || !target.slot().mayPlace(target.stack())
                || target.stack().getCount() > target.slot().getMaxStackSize(target.stack())) return false;
            needed.merge(StackedContents.getStackingIndex(target.stack()), target.stack().getCount(), Integer::sum);
        }
        var fromBag = new HashMap<StackKey, Integer>();
        for (var need : needed.entrySet()) {
            int amount = Math.max(0, need.getValue() - atHand.getOrDefault(need.getKey(), 0));
            if (amount == 0) continue;
            var key = new StackKey(StackedContents.fromStackingIndex(need.getKey()));
            if (bag.count(key).compareTo(BigInteger.valueOf(amount)) < 0) return false;
            fromBag.put(key, amount);
        }
        if (fromBag.isEmpty()) return false;

        // All destination slots and both sources were just checked on this server thread.
        // Extract ordinary inventory first; never touch independently stored equipment.
        for (int i = 0; i < 36; i++) {
            var stack = inventory.getItem(i);
            if (stack.isEmpty() || new StackKey(stack).individual()) continue;
            int raw = StackedContents.getStackingIndex(stack);
            int take = Math.min(needed.getOrDefault(raw, 0), stack.getCount());
            if (take > 0) {
                inventory.removeItem(i, take);
                needed.merge(raw, -take, Integer::sum);
            }
        }
        fromBag.forEach((key, amount) -> bag.withdraw(key, amount, amount, n -> n));
        for (var target : targets) target.slot().set(target.stack());
        inventory.setChanged();
        menu.broadcastChanges();
        access.data().setDirty();
        fromBag.keySet().forEach(key -> BackpackServer.recipeStockChanged(player, access, key));
        return true;
    }

    private static boolean appropriateRecipe(RecipeBookMenu<?, ?> menu, RecipeHolder<?> recipe) {
        var type = recipe.value().getType();
        return switch (menu.getRecipeBookType()) {
            case CRAFTING -> type == RecipeType.CRAFTING;
            case FURNACE -> type == RecipeType.SMELTING;
            case BLAST_FURNACE -> type == RecipeType.BLASTING;
            case SMOKER -> type == RecipeType.SMOKING;
        };
    }
}
