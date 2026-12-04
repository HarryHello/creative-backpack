package io.github.harryhello.creativebackpack.fabric.mixin;

import io.github.harryhello.creativebackpack.fabric.FabricLitematicaCompat;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "fi.dy.masa.litematica.materials.MaterialListEntry", remap = false)
abstract class LitematicaMaterialListEntryMixin {
    @Shadow(remap = false) public abstract ItemStack getStack();

    @Inject(method = "getCountAvailable()I", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void creativeBackpack$personalAvailability(CallbackInfoReturnable<Integer> result) {
        int carried = result.getReturnValueI();
        int combined = FabricLitematicaCompat.withPersonalStock(getStack(), carried);
        if (combined != carried) result.setReturnValue(combined);
    }
}
