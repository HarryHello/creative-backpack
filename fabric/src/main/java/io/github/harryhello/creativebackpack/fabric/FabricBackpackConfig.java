package io.github.harryhello.creativebackpack.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import io.github.harryhello.creativebackpack.client.BackpackSettingsScreen;
import io.github.harryhello.creativebackpack.client.BackpackSettingsScreen.LocalToggle;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

public final class FabricBackpackConfig implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        if (!FabricLoader.getInstance().isModLoaded("litematica")) return BackpackSettingsScreen::new;
        return parent -> new BackpackSettingsScreen(parent, new LocalToggle(
            () -> Component.translatable(FabricLitematicaCompat.enabled()
                ? "creative_backpack.settings.litematica.on" : "creative_backpack.settings.litematica.off"),
            () -> FabricLitematicaCompat.setEnabled(!FabricLitematicaCompat.enabled()),
            Component.translatable("creative_backpack.settings.litematica.hint"),
            Component.translatable("creative_backpack.compat.litematica.unsaved")));
    }
}
