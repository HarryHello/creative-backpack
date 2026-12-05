package io.github.harryhello.creativebackpack.mixin;

import java.util.function.BooleanSupplier;
import io.github.harryhello.creativebackpack.SqliteBackpackStore;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftServer.class)
abstract class BackpackStorageLifecycleMixin {
    @Inject(method = "tickServer", at = @At("TAIL"), require = 1)
    private void creativeBackpack$tickStorage(BooleanSupplier hasTime, CallbackInfo ci) {
        SqliteBackpackStore.tick((MinecraftServer)(Object)this);
    }

    @Inject(method = "saveAllChunks", at = @At("HEAD"), require = 1)
    private void creativeBackpack$saveStorage(boolean suppressLogs, boolean flush, boolean force,
                                               CallbackInfoReturnable<Boolean> cir) {
        SqliteBackpackStore.save((MinecraftServer)(Object)this, flush);
    }

    @Inject(method = "stopServer", at = @At("RETURN"), require = 1)
    private void creativeBackpack$closeStorage(CallbackInfo ci) {
        SqliteBackpackStore.close((MinecraftServer)(Object)this);
    }
}
