package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;

/** {@link DirectBatchSink} over the AE2 adapter that the provider itself pushes into. */
final class AdapterSink implements DirectBatchSink {
    private final ProviderAccess provider;
    private final PatternProviderTarget target;
    private final long targetPos;

    AdapterSink(ProviderAccess provider, PatternProviderTarget target, long targetPos) {
        this.provider = provider;
        this.target = target;
        this.targetPos = targetPos;
    }

    /**
     * The largest batch whose every key fits the target now, or 0 while the provider's send list still
     * holds items: a fast push never adds to a send list, so it cannot grow however large the operation
     * budget (a quantum computer's) is. The batch is also bounded so that no amount overflows a long.
     * Flat patterns have one key per AE key type ({@link FlatPatterns}), so their keys do not share the
     * target's space and the per-key probe is exact.
     */
    @Override
    public long probeMaxBatches(FlatPattern pattern, long limit) {
        if (provider.aco$sendsPending()) {
            return 0;
        }
        long copies = Math.min(limit, overflowCap(pattern));
        for (int i = 0; i < pattern.keys().length && copies > 0; i++) {
            long fit = target.insert(pattern.keys()[i], copies * pattern.amounts()[i], Actionable.SIMULATE);
            copies = Math.min(copies, fit / pattern.amounts()[i]);
        }
        return copies > 0 && fitsExactly(pattern, copies) ? copies : 0;
    }

    private static long overflowCap(FlatPattern pattern) {
        long largest = 1;
        for (long amount : pattern.amounts()) {
            largest = Math.max(largest, amount);
        }
        return Long.MAX_VALUE / largest;
    }

    private boolean fitsExactly(FlatPattern pattern, long copies) {
        for (int i = 0; i < pattern.keys().length; i++) {
            long amount = copies * pattern.amounts()[i];
            if (target.insert(pattern.keys()[i], amount, Actionable.SIMULATE) != amount) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean insertBatches(FlatPattern pattern, long copies) {
        boolean complete = true;
        for (int i = 0; i < pattern.keys().length; i++) {
            long amount = copies * pattern.amounts()[i];
            long inserted = target.insert(pattern.keys()[i], amount, Actionable.MODULATE);
            if (inserted < amount) {
                provider.aco$addToSendList(pattern.keys()[i], amount - inserted);
                complete = false;
            }
        }
        return complete;
    }

    @Override
    public long targetPos() {
        return targetPos;
    }
}
