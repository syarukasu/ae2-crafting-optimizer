package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.api.CopyBatchPort;

/**
 * What the last push of a {@link PushStep} handed to its provider, kept for the booking that follows it
 * (step 2): the copies taken, and the copies handed over when it threw (stranded), with how many of their
 * keys left the job. One receipt per step, {@link #reset} before each push; it allocates nothing.
 * <ul>
 *   <li>AE2's {@code pushPattern}: each copy is taken whole or not at all; a copy in flight when the
 *       provider threw is stranded with every key, as AE2 puts none back.</li>
 *   <li>A bulk push ({@code ProviderBulk}): what it delivered is taken; a throwing insert strands its
 *       copies with the keys it began to hand over, in key order.</li>
 *   <li>A batch ({@code CopyBatchPort}): what it took is taken; a throw strands the copies it was handing over
 *       with the keys it had begun, in key order. AE2's push per copy may follow it in the same push.</li>
 * </ul>
 */
final class PushReceipt implements CopyBatchPort.Progress {
    private long taken;
    private long stranded;
    private int strandedKeys;

    /** No push yet: nothing taken, nothing stranded. */
    void reset() {
        taken = 0L;
        stranded = 0L;
        strandedKeys = 0;
    }

    /** One copy is about to be handed to {@code pushPattern}: should it throw, the copy is stranded whole. */
    void handing() {
        stranded = 1L;
        strandedKeys = Integer.MAX_VALUE;
    }

    /** {@code pushPattern} returned: the copy in flight was taken or refused, none is stranded. */
    void handed(boolean took) {
        stranded = 0L;
        taken += took ? 1L : 0L;
    }

    @Override
    public void handing(long copies, int keys) {
        stranded = copies;
        strandedKeys = keys;
    }

    /** A batch returned having taken {@code copies} copies: none is stranded. */
    void batched(long copies) {
        stranded = 0L;
        strandedKeys = 0;
        taken += copies;
    }

    /** A bulk push ended (or threw) having delivered {@code pushed} copies and stranded {@code copies}. */
    void bulk(long pushed, long copies, int keys) {
        taken = pushed;
        stranded = copies;
        strandedKeys = keys;
    }

    /** The copies the provider took, also when it threw. */
    long taken() {
        return taken;
    }

    /** The copies the provider was handed when it threw, none of them taken; 0 when the push returned. */
    long stranded() {
        return stranded;
    }

    /** How many stranded copies of input {@code index} (in key order) stay out of the job's inventory. */
    long strandedAt(int index) {
        return index < strandedKeys ? stranded : 0L;
    }
}
