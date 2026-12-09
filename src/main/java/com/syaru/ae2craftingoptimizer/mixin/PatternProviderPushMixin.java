package com.syaru.ae2craftingoptimizer.mixin;

import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.api.TargetVerdictHolder;
import com.syaru.ae2craftingoptimizer.runtime.TargetVerdict;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Caches a pattern provider's target verdict (whether its target takes the v3 fast lane). The provider's
 * {@code pushPattern} itself is not hooked: the jobs a CPU logic keeps run AE2's own push loop as
 * compiled.
 */
@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderPushMixin implements TargetVerdictHolder {
    @Unique
    private TargetVerdict aco$verdict;

    @Override
    public TargetVerdict aco$verdict() {
        if (aco$verdict == null) {
            aco$verdict = new TargetVerdict();
        }
        return aco$verdict;
    }
}
