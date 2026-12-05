package io.github.harryhello.creativebackpack.client.compat;

import java.util.Optional;
import io.github.harryhello.creativebackpack.client.BackpackRecipeFocus;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IClickableIngredientFactory;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IClickableIngredient;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

@JeiPlugin
public final class BackpackJeiPlugin implements IModPlugin {
    @Override public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("creative_backpack", "recipe_focus");
    }

    @Override public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {
            @Override public Optional<? extends IClickableIngredient<?>> getClickableIngredientUnderMouse(
                    IClickableIngredientFactory factory, double mouseX, double mouseY) {
                var hit = BackpackRecipeFocus.at(Minecraft.getInstance().screen, mouseX, mouseY);
                return hit == null ? Optional.empty()
                    : factory.createBuilder(hit.stack()).buildWithArea(hit.x(), hit.y(), hit.size(), hit.size());
            }
        });
    }
}
