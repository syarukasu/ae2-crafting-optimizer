package com.syaru.ae2craftingoptimizer.mixin.waiting;

import com.syaru.ae2craftingoptimizer.optimization.waiting.WaitingIndexAudit;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Records the post-apply audit of every class the Patch 3 waiting mixins touch. */
public final class WaitingIndexMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
        // No configuration: every waiting mixin applies, and the audit decides whether the gate may skip.
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        // Targets are fixed by the mixin annotations.
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        // The audit needs the class after this mixin, so it runs in postApply.
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        WaitingIndexAudit.recordApplied(mixinClassName, targetClass);
    }
}
