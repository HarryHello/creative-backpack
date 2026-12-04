package io.github.harryhello.creativebackpack.client;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Catalog presentation only. Ownership and placement remain separate server checks. */
final class OperatorCatalogVisibility {
    private OperatorCatalogVisibility() {}

    static boolean showOperatorCatalog(Minecraft game) {
        // Vanilla also checks for Creative mode before showing its own menu. This is the survival view.
        return game.player != null && game.player.hasPermissions(Commands.LEVEL_GAMEMASTERS)
            && game.options.operatorItemsTab().get();
    }

    static boolean allowDefault(Minecraft game, ItemStack stack) {
        return !isOperatorItem(stack) || showOperatorCatalog(game);
    }

    private static boolean isOperatorItem(ItemStack stack) {
        // The raw registry fallback must not expose the hidden OP-only entries of the 1.21.1 tab.
        // Preset operator paintings are variants supplied by the vanilla tab, not raw registry defaults.
        return stack.is(Items.COMMAND_BLOCK) || stack.is(Items.CHAIN_COMMAND_BLOCK)
            || stack.is(Items.REPEATING_COMMAND_BLOCK) || stack.is(Items.COMMAND_BLOCK_MINECART)
            || stack.is(Items.JIGSAW) || stack.is(Items.STRUCTURE_BLOCK) || stack.is(Items.STRUCTURE_VOID)
            || stack.is(Items.BARRIER) || stack.is(Items.DEBUG_STICK) || stack.is(Items.LIGHT);
    }
}
