package io.github.harryhello.creativebackpack.mixin;

import com.mojang.brigadier.CommandDispatcher;
import io.github.harryhello.creativebackpack.BackpackCommands;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Commands.class)
abstract class BackpackCommandsMixin {
    @Inject(method = "<init>", at = @At("TAIL"), require = 1)
    private void creativeBackpack$register(Commands.CommandSelection selection, CommandBuildContext build, CallbackInfo ci) {
        CommandDispatcher<CommandSourceStack> dispatcher = ((Commands) (Object) this).getDispatcher();
        BackpackCommands.register(dispatcher, build);
    }

    @Inject(method = "sendCommands", at = @At("HEAD"), require = 1)
    private void creativeBackpack$aliasesForClient(ServerPlayer player, CallbackInfo ci) {
        BackpackCommands.registerAliases(((Commands) (Object) this).getDispatcher());
    }
}
