package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.api.FlatPatternHolder;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** M4: caches the flat form on the immutable pattern object, with the key index generation it was built under. */
@Mixin(value = AEProcessingPattern.class, remap = false)
public abstract class ProcessingPatternFlatMixin implements FlatPatternHolder {
    @Unique
    private FlatPattern aco$flat;
    @Unique
    private int aco$flatGeneration;

    @Override
    public FlatPattern aco$flat() {
        return aco$flat;
    }

    @Override
    public int aco$flatGeneration() {
        return aco$flatGeneration;
    }

    @Override
    public void aco$flat(FlatPattern flat, int generation) {
        aco$flat = flat;
        aco$flatGeneration = generation;
    }
}
