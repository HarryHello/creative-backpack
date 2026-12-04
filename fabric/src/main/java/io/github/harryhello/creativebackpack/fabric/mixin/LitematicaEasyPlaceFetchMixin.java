package io.github.harryhello.creativebackpack.fabric.mixin;

import io.github.harryhello.creativebackpack.fabric.FabricBackpackFetch;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

/** Published Fabric 1.21.1 / Litematica 0.19.61. Stock fetch only; Litematica owns the next placement. */
@Pseudo
@Mixin(targets = "fi.dy.masa.litematica.util.WorldUtils", remap = false)
abstract class LitematicaEasyPlaceFetchMixin {
    // A third-party call site uses the exact published intermediary descriptor. Capture just
    // the established local frame; fail softly on another shape rather than altering placement.
    @Inject(method = "doEasyPlaceAction", at = @At(value = "INVOKE_ASSIGN", remap = false,
        target = "Lfi/dy/masa/litematica/util/EntityUtils;getUsedHandForItem(Lnet/minecraft/class_1657;Lnet/minecraft/class_1799;)Lnet/minecraft/class_1268;"),
        locals = LocalCapture.CAPTURE_FAILSOFT, require = 0, remap = false)
    private static void creativeBackpack$fetchIfMissing(Minecraft game,
                                                       CallbackInfoReturnable<InteractionResult> result,
                                                       @Coerce Object traceWrapper, double reach, BlockHitResult trace,
                                                       HitResult vanillaTrace, BlockPos pos, @Coerce Level schematic,
                                                       BlockState wanted, ItemStack material, BlockState actual,
                                                       InteractionHand hand) {
        // Native schematic pick ran first. Keep the original result and feedback: the
        // fetch may be denied. A later native click/tick can use the synchronized stack.
        if (hand == null) FabricBackpackFetch.requestPlacement(material);
    }
}
