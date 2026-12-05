package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import io.github.harryhello.creativebackpack.core.BackpackInventory;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.recipebook.PlaceRecipe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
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

    public static boolean supports(RecipeBookMenu<?, ?> menu) { return ContainerAccess.supports(menu); }

    private static ArrayList<Slot> inputSlots(RecipeBookMenu<?, ?> menu) {
        var result = new ArrayList<Slot>();
        for (int i = 0; i < menu.getSize(); i++) {
            if (i != menu.getResultSlotIndex() && menu.shouldMoveToInventory(i)) result.add(menu.getSlot(i));
        }
        return result;
    }

    static TreeMap<Integer, Integer> materialBudget(BackpackInventory<StackKey> bag) {
        return materialBudget(bag, key -> true);
    }

    static TreeMap<Integer, Integer> materialBudget(BackpackInventory<StackKey> bag,
                                                    java.util.function.Predicate<StackKey> usable) {
        var result = new TreeMap<Integer, Integer>();
        for (var entry : bag.orderedEntries()) {
            if (entry.getKey().individual() || !usable.test(entry.getKey())) continue;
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
            || !supports(menu) || !menu.getCarried().isEmpty() || !recipe.value().canCraftInDimensions(
                menu.getGridWidth(), menu.getGridHeight()) || !appropriateRecipe(menu, recipe)) return false;
        var access = BackpackServer.recipeAccess(player, menu);
        if (access == null || !BackpackServer.recipeSourceWasShown(player, menu, access.id())) return false;
        var inputs = inputSlots(menu);
        var bag = access.data().ledger();
        var inventory = player.getInventory();
        if (inputs.stream().anyMatch(slot -> !slot.getItem().isEmpty())) {
            if (!matches(menu, recipe)) return false; // vanilla handles a different occupied recipe
            var targets = repeatPlacement(inputs, inventory, bag, craftAll, key -> !BackpackDebtPolicy.blocks(player, key));
            return !targets.isEmpty() && apply(player, menu, access, targets, bag, true);
        }
        var vanilla = new StackedContents();
        inventory.fillStackedContents(vanilla);
        if (!craftAll && vanilla.canCraft(recipe.value(), null)) return false; // keep vanilla behavior when enough is at hand.

        var available = new StackedContents();
        for (int i = 0; i < 36; i++) {
            var stack = inventory.getItem(i);
            if (stack.isEmpty() || new StackKey(stack).individual()) continue;
            available.accountStack(stack);
        }
        addBudget(available, materialBudget(bag, key -> !BackpackDebtPolicy.blocks(player, key)));
        var targets = freshTargets(menu, recipe, craftAll, available);
        return !targets.isEmpty() && apply(player, menu, access, targets, bag, false);
    }

    private static List<Target> freshTargets(RecipeBookMenu<?, ?> menu, RecipeHolder<?> recipe,
                                             boolean craftAll, StackedContents available) {
        var selected = new IntArrayList();
        int batches = craftAll ? available.getBiggestCraftableStack(recipe, 64, null) : 1;
        if (batches <= 0 || !available.canCraft(recipe.value(), selected, batches)) return List.of();
        for (int raw : selected) if (raw != 0) batches = Math.min(batches,
            StackedContents.fromStackingIndex(raw).getMaxStackSize());
        if (batches <= 0) return List.of();
        var targets = new ArrayList<Target>();
        PlaceRecipe<Integer> planner = (raw, slotId, amount, x, y) -> {
            if (raw != 0 && slotId >= 0 && slotId < menu.getSize() && slotId != menu.getResultSlotIndex()
                && menu.shouldMoveToInventory(slotId))
                targets.add(new Target(menu.getSlot(slotId), StackedContents.fromStackingIndex(raw).copyWithCount(amount)));
        };
        planner.placeRecipe(menu.getGridWidth(), menu.getGridHeight(), menu.getResultSlotIndex(),
            recipe, selected.iterator(), batches);
        if (targets.size() != selected.intStream().filter(id -> id != 0).count()) return List.of();
        return targets;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean matches(RecipeBookMenu<?, ?> menu, RecipeHolder<?> recipe) {
        // The caller checked the recipe type and exact vanilla menu family.
        return ((RecipeBookMenu) menu).recipeMatches((RecipeHolder) recipe);
    }

    private static HashMap<StackKey, Integer> inventoryCounts(Inventory inventory) {
        var result = new HashMap<StackKey, Integer>();
        for (int i = 0; i < 36; i++) {
            var stack = inventory.getItem(i);
            if (stack.isEmpty()) continue;
            var key = new StackKey(stack);
            if (!key.individual()) result.merge(key, stack.getCount(), Integer::sum);
        }
        return result;
    }

    private static ArrayList<Target> repeatPlacement(List<Slot> inputs,
                                                     Inventory inventory,
                                                     BackpackInventory<StackKey> bag, boolean craftAll,
                                                     java.util.function.Predicate<StackKey> usable) {
        var populated = inputs.stream().filter(Slot::hasItem).toList();
        if (populated.isEmpty() || populated.stream().anyMatch(slot -> new StackKey(slot.getItem()).individual()))
            return new ArrayList<>();
        int min = Integer.MAX_VALUE, limit = Integer.MAX_VALUE;
        for (var slot : populated) {
            var stack = slot.getItem();
            min = Math.min(min, stack.getCount());
            limit = Math.min(limit, Math.min(stack.getMaxStackSize(), slot.getMaxStackSize(stack)));
        }
        if (min >= limit) return new ArrayList<>();
        var atHand = inventoryCounts(inventory);
        int amount = repeatAmount(populated, atHand, bag, craftAll, min + 1, limit, usable);
        var targets = new ArrayList<Target>();
        if (amount != 0) {
            for (var slot : populated) {
                if (slot.getItem().getCount() < amount) targets.add(new Target(slot, slot.getItem().copyWithCount(amount)));
            }
        }
        return targets;
    }

    // Find the largest complete placement without taking anything until every exact ingredient fits.
    static int repeatAmount(List<Slot> populated, Map<StackKey, Integer> atHand,
                            BackpackInventory<StackKey> bag, boolean craftAll, int low, int high) {
        return repeatAmount(populated, atHand, bag, craftAll, low, high, key -> true);
    }

    private static int repeatAmount(List<Slot> populated, Map<StackKey, Integer> atHand,
                                    BackpackInventory<StackKey> bag, boolean craftAll, int low, int high,
                                    java.util.function.Predicate<StackKey> usable) {
        int best = 0;
        if (!craftAll) high = low;
        while (low <= high) {
            int candidate = low + (high - low) / 2;
            var needed = new HashMap<StackKey, Integer>();
            for (var slot : populated) {
                var stack = slot.getItem();
                needed.merge(new StackKey(stack), Math.max(0, candidate - stack.getCount()), Integer::sum);
            }
            boolean enough = needed.entrySet().stream().allMatch(entry -> {
                int shortage = entry.getValue() - atHand.getOrDefault(entry.getKey(), 0);
                return shortage <= 0 || usable.test(entry.getKey())
                    && bag.count(entry.getKey()).compareTo(BigInteger.valueOf(shortage)) >= 0;
            });
            if (enough) {
                best = candidate;
                low = candidate + 1;
            } else high = candidate - 1;
        }
        return best;
    }

    private static boolean apply(ServerPlayer player, RecipeBookMenu<?, ?> menu, BackpackServer.RecipeAccess access,
                                 List<Target> targets, BackpackInventory<StackKey> bag, boolean topUp) {
        var inventory = player.getInventory();
        var atHand = inventoryCounts(inventory);
        var needed = new HashMap<StackKey, Integer>();
        for (var target : targets) {
            var slot = target.slot();
            var before = slot.getItem();
            if (!slot.mayPlace(target.stack()) || target.stack().getCount() > slot.getMaxStackSize(target.stack())
                || target.stack().getCount() > target.stack().getMaxStackSize()
                || (!before.isEmpty() && (!topUp || !ItemStack.isSameItemSameComponents(before, target.stack())))) return false;
            int amount = target.stack().getCount() - before.getCount();
            if (amount <= 0) return false;
            needed.merge(new StackKey(target.stack()), amount, Integer::sum);
        }
        var fromBag = new HashMap<StackKey, Integer>();
        for (var need : needed.entrySet()) {
            int amount = Math.max(0, need.getValue() - atHand.getOrDefault(need.getKey(), 0));
            if (amount == 0) continue;
            if (BackpackDebtPolicy.blocks(player, need.getKey()) || bag.count(need.getKey()).compareTo(BigInteger.valueOf(amount)) < 0) return false;
            fromBag.put(need.getKey(), amount);
        }
        if (!topUp && fromBag.isEmpty()) return false;

        // Consume only the new units, looking in the player's inventory before the authorized bag.
        for (int i = 0; i < 36; i++) {
            var stack = inventory.getItem(i);
            if (stack.isEmpty()) continue;
            var key = new StackKey(stack);
            int take = Math.min(needed.getOrDefault(key, 0), stack.getCount());
            if (take > 0) {
                inventory.removeItem(i, take);
                needed.merge(key, -take, Integer::sum);
            }
        }
        fromBag.forEach((key, amount) -> bag.withdraw(key, amount, amount, n -> n));
        for (var target : targets) {
            var before = target.slot().getItem();
            var key = new StackKey(target.stack());
            int funded = Math.min(fromBag.getOrDefault(key, 0), target.stack().getCount() - before.getCount());
            if (funded > 0) fromBag.put(key, fromBag.get(key) - funded);
            BackpackMenuOverflow.keepOrigin(before, target.stack());
            BackpackServer.rememberRecipeOverflow(player, menu, access, target.stack(), funded);
            target.slot().set(target.stack());
        }
        inventory.setChanged();
        menu.broadcastChanges();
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
