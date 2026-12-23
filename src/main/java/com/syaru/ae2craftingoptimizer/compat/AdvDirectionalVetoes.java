package com.syaru.ae2craftingoptimizer.compat;

import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;

/**
 * Whether no other mod's mixin changes a method of the push {@link AdvDirectionalBatch} reproduces. Read once, on
 * the first directional batch, after the mixins of every mod were applied.
 */
final class AdvDirectionalVetoes {
    private static final String[] AUDITED = {"net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache$1",
        "net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern", "appeng.crafting.pattern.AEProcessingPattern"};
    /** Declared after {@link #AUDITED}, which it reads. */
    static final boolean CLEAR = clear();

    private AdvDirectionalVetoes() {
    }

    private static boolean clear() {
        boolean clear = true;
        for (String name : AUDITED) {
            clear &= !ForeignMixins.methodsVetoed(name, ShapeChecks.methods("AdvDirectionalBatchMixin", name));
        }
        return clear;
    }
}
