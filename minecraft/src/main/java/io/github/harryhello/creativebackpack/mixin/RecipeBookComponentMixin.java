package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.ClientRecipeMaterials;
import io.github.harryhello.creativebackpack.client.BackpackPanel;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.inventory.RecipeBookMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RecipeBookComponent.class)
abstract class RecipeBookComponentMixin {
    @Shadow @Final private StackedContents stackedContents;
    @Shadow protected RecipeBookMenu<?, ?> menu;
    @Shadow public abstract boolean isVisible();
    @Shadow private void updateStackedContents() { throw new AssertionError(); }
    @Unique private long creativeBackpack$seenStock;

    @Inject(method = "toggleVisibility", at = @At("HEAD"), require = 1)
    private void creativeBackpack$swapSidebar(CallbackInfo ci) {
        BackpackPanel.beforeRecipeToggle((RecipeBookComponent) (Object) this);
    }

    @Inject(method = {"initVisuals", "updateStackedContents"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/inventory/RecipeBookMenu;fillCraftSlotsStackedContents(Lnet/minecraft/world/entity/player/StackedContents;)V",
        shift = At.Shift.AFTER))
    private void creativeBackpack$includeStock(CallbackInfo ci) {
        ClientRecipeMaterials.include(menu, stackedContents);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void creativeBackpack$refresh(CallbackInfo ci) {
        long revision = ClientRecipeMaterials.revision();
        if (isVisible() && creativeBackpack$seenStock != revision) {
            creativeBackpack$seenStock = revision;
            updateStackedContents();
        }
    }
}
