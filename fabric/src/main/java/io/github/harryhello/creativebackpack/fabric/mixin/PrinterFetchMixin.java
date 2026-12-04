package io.github.harryhello.creativebackpack.fabric.mixin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import io.github.harryhello.creativebackpack.fabric.FabricBackpackFetch;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "me.aleksilassila.litematica.printer.guides.Guide", remap = false)
abstract class PrinterFetchMixin {
    @Unique private static final String creativeBackpack$PLACEMENT_CLASS =
        "me.aleksilassila.litematica.printer.guides.placement.PlacementGuide";
    @Unique private static int creativeBackpack$lastRequestedTick = Integer.MIN_VALUE;
    @Unique private static final LinkedHashMap<Item, Long> creativeBackpack$retryAfter = new LinkedHashMap<>();

    @Shadow(remap = false) protected abstract List<ItemStack> getRequiredItems();

    // Keep the original missing result. The printer may proceed on a later tick only after
    // vanilla inventory synchronization brings the real stock into the player's inventory.
    @Inject(method = "getRequiredItem", at = @At("RETURN"), require = 0, remap = false)
    private void creativeBackpack$afterInventoryMiss(LocalPlayer player,
            CallbackInfoReturnable<Optional<ItemStack>> cir) {
        var game = Minecraft.getInstance();
        if (cir.getReturnValue().isPresent() || game.player != player || game.screen != null
                || game.gameMode == null || game.gameMode.getPlayerMode() != GameType.SURVIVAL
                || player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()
                || player.tickCount == creativeBackpack$lastRequestedTick
                || !creativeBackpack$isPlacementGuide()) return;
        long now = Util.getMillis();
        for (var candidate : getRequiredItems()) {
            var item = candidate.getItem();
            if (candidate.isEmpty() || !(item instanceof BlockItem) || !candidate.getComponentsPatch().isEmpty()
                    || creativeBackpack$retryAfter.getOrDefault(item, 0L) > now) continue;
            if (!FabricBackpackFetch.requestPlacement(candidate)) continue;
            creativeBackpack$lastRequestedTick = player.tickCount;
            // No acknowledgement is needed to let a later scan try another material.
            creativeBackpack$retryAfter.remove(item);
            creativeBackpack$retryAfter.put(item, now + 1200);
            if (creativeBackpack$retryAfter.size() > 32) creativeBackpack$retryAfter.pollFirstEntry();
            return;
        }
    }

    @Unique
    private boolean creativeBackpack$isPlacementGuide() {
        for (Class<?> type = getClass(); type != null; type = type.getSuperclass())
            if (creativeBackpack$PLACEMENT_CLASS.equals(type.getName())) return true;
        return false;
    }
}
