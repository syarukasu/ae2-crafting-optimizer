package com.syaru.ae2craftingoptimizer.api;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.runtime.CopyInputs;

/**
 * A crafting provider that keeps what it is pushed in its own inventory, without targets, capacity or send
 * list, and so takes many copies of one pattern in one call: GTCEu's ME pattern buffer (a mixin), or a
 * stand-in in fixtures. The result equals as many calls of the provider's own {@code pushPattern}, its
 * change notification sent once instead of once per copy (its listeners only reschedule work, which any
 * number of calls leaves the same). Copies the port does not take go to {@code pushPattern} one by one.
 */
public interface CopyBatchPort {
    /**
     * Whether a batch of {@code details} may start: everything the provider's {@code pushPattern} requires,
     * and nothing in its class or its pattern that the batch would not reproduce. Otherwise the provider keeps
     * its own push.
     */
    boolean aco$batchReady(IPatternDetails details);

    /**
     * Puts up to {@code copies} copies of {@code inputs} into the provider at once; returns the copies it took.
     * It takes fewer, possibly none, when a stored amount would pass {@code Long.MAX_VALUE} or a key is not one
     * it keeps; nothing of a copy it did not take is stored. Before it hands over input {@code i} (in key order)
     * it reports {@code progress.handing(copies taken, i + 1)}, so that a throw strands exactly that.
     */
    long aco$batchPush(IPatternDetails details, CopyInputs inputs, long copies, Progress progress);

    /** Where a batch stands while it hands its inputs over. */
    interface Progress {
        /** {@code copies} copies are being handed over and the first {@code keys} keys of them have begun. */
        void handing(long copies, int keys);
    }
}
