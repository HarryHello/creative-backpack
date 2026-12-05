package io.github.harryhello.creativebackpack.mixin;

import io.github.harryhello.creativebackpack.BackpackCommands;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftServer.class)
abstract class BackpackCommandAliasesMixin {
    @Inject(method = "getCommands", at = @At("RETURN"), require = 1)
    private void creativeBackpack$aliasesForServer(CallbackInfoReturnable<Commands> cir) {
        if (((MinecraftServer) (Object) this).isSameThread())
            BackpackCommands.registerAliases(cir.getReturnValue().getDispatcher());
    }
}
