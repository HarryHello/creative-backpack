package io.github.harryhello.creativebackpack;

import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import io.github.harryhello.creativebackpack.api.BackpackId;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** Runs only at vanilla's menu-return overflow point, after vanilla tried every player inventory slot. */
public final class BackpackMenuOverflow {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ThreadLocal<AbstractContainerMenu> RETURNING = new ThreadLocal<>();
    // ItemStack uses identity semantics. Weak keys avoid keeping a carried stack alive after ordinary moves.
    private static final Map<ItemStack, Origin> ORIGINS = Collections.synchronizedMap(new WeakHashMap<>());

    record Origin(WeakReference<AbstractContainerMenu> menu, BackpackId source,
                  Predicate<ServerPlayer> guard, int count) {}

    private BackpackMenuOverflow() {}

    static void rememberSharedOrigin(AbstractContainerMenu menu, ItemStack stack, BackpackId id,
                                     Predicate<ServerPlayer> guard, int count) {
        if (stack.isEmpty() || id.kind() != BackpackId.Kind.SHARED || count <= 0) return;
        // If two separate shared bags funded a matching stack, we cannot tell which
        // remaining units survived vanilla merges or crafting. Keep its vanilla fallback.
        ORIGINS.compute(stack, (key, old) -> {
            if (old == null) return new Origin(new WeakReference<>(menu), id, guard, count);
            if (!id.equals(old.source()) || old.menu().get() != menu)
                return new Origin(new WeakReference<>(menu), null, guard, 0);
            return new Origin(new WeakReference<>(menu), id, guard, Math.min(stack.getCount(), old.count() + count));
        });
    }

    static void keepOrigin(ItemStack before, ItemStack after) {
        var prior = takeOrigin(before);
        if (prior != null) ORIGINS.put(after, new Origin(prior.menu(), prior.source(), prior.guard(),
            Math.min(prior.count(), before.getCount())));
    }

    static Origin takeOrigin(ItemStack stack) { return ORIGINS.remove(stack); }

    public static void returnStack(AbstractContainerMenu menu, Inventory inventory, ItemStack stack) {
        var prior = RETURNING.get();
        RETURNING.set(menu);
        try {
            inventory.placeItemBackInInventory(stack);
        } finally {
            if (prior == null) RETURNING.remove();
            else RETURNING.set(prior);
        }
    }

    public static boolean storeInsteadOfDropping(Player player, ItemStack stack) {
        var menu = RETURNING.get();
        if (menu == null || !(player instanceof ServerPlayer server) || stack.isEmpty()) return false;
        var origin = takeOrigin(stack);
        BackpackServer.RecipeAccess access;
        StackKey key = new StackKey(stack);
        int amount = origin == null ? stack.getCount() : Math.min(stack.getCount(), origin.count());
        try {
            access = BackpackServer.overflowAccess(server, menu, origin);
            if (access == null || amount == 0) return false;
            access.data().deposit(key, BigInteger.valueOf(amount));
        } catch (RuntimeException ex) {
            // A bag that fails to load isn't grounds to erase a legitimate vanilla return.
            LOGGER.warn("Could not store menu overflow; leaving the stack to vanilla", ex);
            return false;
        }
        stack.shrink(amount);
        BackpackServer.recipeStockChanged(server, access, key);
        // If the player merged extra matching items into a shared-origin stack, don't donate
        // those additional items to the shared bag. Any leftover still follows vanilla's drop.
        return stack.isEmpty();
    }
}
