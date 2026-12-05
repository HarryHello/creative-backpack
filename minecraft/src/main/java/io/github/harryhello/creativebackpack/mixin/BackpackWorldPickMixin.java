package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.client.ClientBackpackGestures;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class BackpackWorldPickMixin {
    @Inject(method = "pickBlock", at = @At("TAIL"), require = 1)
    private void creativeBackpack$pickFromStock(CallbackInfo ci) {
        ClientBackpackGestures.worldPick((Minecraft) (Object) this);
    }
}
