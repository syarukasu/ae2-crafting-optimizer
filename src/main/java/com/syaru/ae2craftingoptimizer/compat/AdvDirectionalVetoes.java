package com.syaru.ae2craftingoptimizer.compat;

import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.PushHooks;

/**
 * What other mods' mixins leave of the push {@link AdvDirectionalBatch} reproduces ({@link PushHooks}). Read once, on
 * the first directional batch, after the mixins of every mod were applied.
 */
final class AdvDirectionalVetoes {
    private static final String MIXIN = "AdvDirectionalBatchMixin";
    private static final String PROVIDER = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic";
    private static final String[] AUDITED = {"net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache$1",
        "net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern", "appeng.crafting.pattern.AEProcessingPattern"};
    /** Declared after {@link #AUDITED}, which it reads. */
    private static final int HOOKS = hooks();

    private AdvDirectionalVetoes() {
    }

    /** Whether a batch may stand for the provider's pushes. */
    static boolean clear() {
        return HOOKS != PushHooks.KEPT;
    }

    /** Whether it may not for the first and the last copy of a run. */
    static boolean edged() {
        return HOOKS == PushHooks.EDGED;
    }

    /** Whether a hook counts each push. */
    static boolean counted() {
        return Counted.PUSHES;
    }

    private static final class Counted {
        static final boolean PUSHES = PushHooks.counts(PROVIDER);

        private Counted() {
        }
    }

    private static int hooks() {
        int hooks = PushHooks.of(PROVIDER, ShapeChecks.methods(MIXIN, PROVIDER));
        for (String name : AUDITED) {
            hooks = ForeignMixins.methodsVetoed(name, ShapeChecks.methods(MIXIN, name)) ? PushHooks.KEPT : hooks;
        }
        return hooks;
    }
}
