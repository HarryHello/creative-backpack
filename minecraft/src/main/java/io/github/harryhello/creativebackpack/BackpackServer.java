package io.github.harryhello.creativebackpack;

import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackServer {
    private BackpackServer() {}

    /** Default key-entry adapter. All actions run on the logical server thread. */
    public static void handle(ServerPlayer player, Action action, Consumer<Stock> send) {
        if (!player.isAlive() || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) return;
        if (player.containerMenu != player.inventoryMenu || !player.containerMenu.getCarried().isEmpty()) return;
        var data = BackpackStorage.of(player);
        var ledger = data.scope(BackpackStorage.playerScope(player.getUUID()));
        if (action.kind() == OPEN) {
            send.accept(new Stock(ItemStack.EMPTY, "0"));
            ledger.snapshot().forEach((key, count) -> send.accept(new Stock(key.stack(1), count.toString())));
            return;
        }
        if (action.stack().isEmpty() || (action.kind() != DEPOSIT && action.kind() != WITHDRAW)) return;
        var key = new StackKey(action.stack());
        var inventory = player.getInventory();
        if (action.kind() == DEPOSIT) {
            if (action.slot() < 0 || action.slot() >= 36) return;
            var source = inventory.getItem(action.slot());
            if (source.isEmpty() || !key.equals(new StackKey(source))) return;
            var taken = inventory.removeItem(action.slot(), action.one() ? 1 : source.getCount());
            if (taken.isEmpty()) return;
            ledger.deposit(new StackKey(taken), java.math.BigInteger.valueOf(taken.getCount()));
        } else {
            int offered = action.one() ? 1 : key.stack(1).getMaxStackSize();
            int accepted = ledger.withdraw(key, offered, offered, n -> {
                var stack = key.stack(n);
                inventory.add(stack);
                return n - stack.getCount();
            });
            if (accepted == 0) return;
        }
        inventory.setChanged();
        player.inventoryMenu.broadcastChanges();
        data.setDirty();
        send.accept(new Stock(key.stack(1), ledger.count(key).toString()));
    }
}
