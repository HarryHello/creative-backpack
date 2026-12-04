package io.github.harryhello.creativebackpack.fabric.mixin;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class LitematicaMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String pkg) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        var litematica = FabricLoader.getInstance().getModContainer("litematica");
        if (litematica.isEmpty()) return false;
        if (mixinClassName.endsWith(".LitematicaEasyPlaceFetchMixin")) {
            // Only the published release's exact invocation and local frame are supported.
            return litematica.get().getMetadata().getVersion().getFriendlyString().equals("0.19.61")
                && !FabricLoader.getInstance().isDevelopmentEnvironment();
        }
        return true;
    }
    @Override public void acceptTargets(Set<String> own, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetName, ClassNode target, String mixinName, IMixinInfo info) {}
    @Override public void postApply(String targetName, ClassNode target, String mixinName, IMixinInfo info) {}
}
