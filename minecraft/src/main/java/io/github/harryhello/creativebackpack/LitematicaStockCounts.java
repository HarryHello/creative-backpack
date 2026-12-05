package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.WeakHashMap;
import io.github.harryhello.creativebackpack.api.BackpackId;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

/** Read-only, personal ordinary stock counts for Litematica's material-list display. */
final class LitematicaStockCounts {
    static final int MAX_IDS = 32;
    private static final int TICKS_BETWEEN_REQUESTS = 5;
    private static final BigInteger MAX_COUNT = BigInteger.valueOf(Integer.MAX_VALUE);
    private static final Map<ServerPlayer, Integer> LAST = Collections.synchronizedMap(new WeakHashMap<>());

    private LitematicaStockCounts() {}

    static Stock request(ServerPlayer player, Action action) {
        if (action.session() <= 0 || !action.stack().isEmpty() || action.query().isEmpty()) return null;
        var server = player.serverLevel().getServer();
        int tick = server.getTickCount();
        Integer before = LAST.get(player);
        if (before != null && tick >= before && tick - before < TICKS_BETWEEN_REQUESTS) return null;
        LAST.put(player, tick);
        boolean permitted = player.isAlive() && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
            && BackpackPolicy.allowsDirectAccess();
        // No substitute source: menu sessions, sidebars and shared IDs are wholly ignored.
        var bag = permitted ? BackpackStorage.existing(server, BackpackId.personal(player.getUUID())) : null;
        return new Stock(LITEMATICA_COUNTS_REPLY, action.session(), ItemStack.EMPTY,
            bag == null ? "" : counts(bag, action.query(), item -> !BackpackDebtPolicy.blocks(player, item)), permitted);
    }

    static String counts(BackpackStorage bag, String query) {
        return counts(bag, query, item -> true);
    }

    private static String counts(BackpackStorage bag, String query, java.util.function.Predicate<net.minecraft.world.item.Item> usable) {
        StringBuilder reply = new StringBuilder();
        var ids = new LinkedHashSet<ResourceLocation>();
        for (String raw : query.split("\n", MAX_IDS + 1)) {
            if (ids.size() >= MAX_IDS) break;
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id == null || !id.toString().equals(raw) || !ids.add(id) || !BuiltInRegistries.ITEM.containsKey(id)) continue;
            var stack = BuiltInRegistries.ITEM.get(id).getDefaultInstance();
            if (stack.isEmpty() || !stack.getComponentsPatch().isEmpty() || !usable.test(stack.getItem())) continue;
            var quantity = bag.ledger().count(new StackKey(stack));
            if (quantity.signum() > 0)
                reply.append(id).append('=').append(quantity.min(MAX_COUNT).intValueExact()).append('\n');
        }
        return reply.toString();
    }
}
