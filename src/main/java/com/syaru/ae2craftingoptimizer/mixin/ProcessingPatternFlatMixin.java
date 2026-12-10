package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.api.FlatPatternHolder;
import com.syaru.ae2craftingoptimizer.runtime.FlatPattern;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** M4: caches the flat form on the immutable pattern object. */
@Mixin(value = AEProcessingPattern.class, remap = false)
public abstract class ProcessingPatternFlatMixin implements FlatPatternHolder {
    @Unique
    private FlatPattern aco$flat;

    @Override
    public FlatPattern aco$flat() {
        return aco$flat;
    }

    @Override
    public void aco$flat(FlatPattern flat) {
        aco$flat = flat;
    }
}
