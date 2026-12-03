package io.github.harryhello.creativebackpack.client.compat;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.EmiStackInteraction;
import io.github.harryhello.creativebackpack.client.BackpackRecipeFocus;

@EmiEntrypoint
public final class BackpackEmiPlugin implements EmiPlugin {
    @Override public void register(EmiRegistry registry) {
        registry.addGenericStackProvider((screen, x, y) -> {
            var hit = BackpackRecipeFocus.at(screen, x, y);
            return hit == null ? EmiStackInteraction.EMPTY
                : new EmiStackInteraction(EmiStack.of(hit.stack()), null, false);
        });
    }
}
