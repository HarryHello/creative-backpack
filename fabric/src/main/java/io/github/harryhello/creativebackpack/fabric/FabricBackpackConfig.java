package io.github.harryhello.creativebackpack.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import io.github.harryhello.creativebackpack.client.BackpackSettingsScreen;

public final class FabricBackpackConfig implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> new BackpackSettingsScreen(parent, FabricBackpackClientRules.controls());
    }
}
