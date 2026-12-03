package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.BackpackRecipes;
import net.minecraft.recipebook.ServerPlaceRecipe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlaceRecipe.class)
abstract class ServerPlaceRecipeMixin {
    @Shadow protected RecipeBookMenu<?, ?> menu;

    @Inject(method = "recipeClicked", at = @At("HEAD"), cancellable = true)
    private void creativeBackpack$tryFill(ServerPlayer player, RecipeHolder<?> recipe, boolean craftAll, CallbackInfo ci) {
        if (BackpackRecipes.tryPlace(player, menu, recipe, craftAll)) ci.cancel();
    }
}
