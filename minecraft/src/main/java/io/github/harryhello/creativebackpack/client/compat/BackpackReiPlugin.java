package io.github.harryhello.creativebackpack.client.compat;

import dev.architectury.event.CompoundEventResult;
import io.github.harryhello.creativebackpack.client.BackpackRecipeFocus;
import me.shedaniel.math.Point;
import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.screen.FocusedStackProvider;
import me.shedaniel.rei.api.client.registry.screen.ScreenRegistry;
import me.shedaniel.rei.api.common.entry.EntryStack;
import me.shedaniel.rei.api.common.util.EntryStacks;
import net.minecraft.client.gui.screens.Screen;

public class BackpackReiPlugin implements REIClientPlugin {
    @Override public void registerScreens(ScreenRegistry registry) {
        registry.registerFocusedStack(new FocusedStackProvider() {
            @Override public double getPriority() { return 10; }
            @Override public CompoundEventResult<EntryStack<?>> provide(Screen screen, Point mouse) {
                var hit = BackpackRecipeFocus.at(screen, mouse.getX(), mouse.getY());
                return hit == null ? CompoundEventResult.pass() : CompoundEventResult.interruptTrue(EntryStacks.of(hit.stack()));
            }
        });
    }
}
