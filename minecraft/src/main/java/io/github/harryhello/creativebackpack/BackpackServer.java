package io.github.harryhello.creativebackpack;

import java.math.BigInteger;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import static io.github.harryhello.creativebackpack.BackpackPackets.*;

public final class BackpackServer {
    private BackpackServer() {}

    /** The real player menu owns the cursor across every tab. The server alone moves stock. */
    public static void handle(ServerPlayer player, Action action, Consumer<Stock> send) {
        if (!player.isAlive() || player.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) return;
        var menu = player.inventoryMenu;
        if (player.containerMenu != menu) return;
        var data = BackpackStorage.of(player);
        var ledger = data.scope(BackpackStorage.playerScope(player.getUUID()));
        if (action.kind() == OPEN) {
            send.accept(new Stock(ItemStack.EMPTY, "0", false));
            ledger.snapshot().forEach((key, count) -> send.accept(new Stock(key.stack(1), count.toString(), false)));
            return;
        }
        if (action.stack().isEmpty()) return;
        var key = new StackKey(action.stack());
        var inventory = player.getInventory();
        var cursor = menu.getCarried();
        boolean changed = false;
        switch (action.kind()) {
            case DEPOSIT_HOTBAR -> {
                var source = cursor.isEmpty() && action.slot() >= 0 && action.slot() < 9
                    ? inventory.getItem(action.slot()) : ItemStack.EMPTY;
                if (!source.isEmpty() && key.equals(new StackKey(source))) {
                    var taken = inventory.removeItem(action.slot(), action.rightClick() ? 1 : source.getCount());
                    if (!taken.isEmpty()) {
                        ledger.deposit(key, BigInteger.valueOf(taken.getCount()));
                        inventory.setChanged();
                        changed = true;
                    }
                }
            }
            case DEPOSIT_CURSOR -> {
                if (!cursor.isEmpty() && key.equals(new StackKey(cursor))) {
                    int n = action.rightClick() ? 1 : cursor.getCount();
                    ledger.deposit(key, BigInteger.valueOf(n));
                    menu.setCarried(cursor.copyWithCount(cursor.getCount() - n));
                    changed = true;
                }
            }
            case PICK_UP -> {
                if (cursor.isEmpty()) {
                    changed = ledger.pickUp(key, key.stack(1).getMaxStackSize(), action.rightClick(), n -> {
                        menu.setCarried(key.stack(n));
                        return n;
                    }) != 0;
                }
            }
            default -> { return; }
        }
        if (changed) {
            data.setDirty();
            // Uses vanilla carried-item and slot synchronization, including menu close handling.
            menu.broadcastChanges();
        }
        send.accept(new Stock(key.stack(1), ledger.count(key).toString(), true));
    }
}
