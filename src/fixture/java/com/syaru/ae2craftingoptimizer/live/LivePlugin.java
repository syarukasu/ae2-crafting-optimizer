package com.syaru.ae2craftingoptimizer.live;

import com.syaru.ae2craftingoptimizer.runtime.audit.AppliedMixins;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** ACO's compat plugin without its questions to the running game. */
public final class LivePlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
        AppliedMixins.install();
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> own, Set<String> other) {
        // The config declares the full target set.
    }

    @Override
    public List<String> getMixins() {
        return List.of();
    }

    @Override
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        // Nothing to rewrite.
    }

    @Override
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        // Nothing to rewrite.
    }
}
