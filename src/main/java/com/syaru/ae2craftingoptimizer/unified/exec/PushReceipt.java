package com.syaru.ae2craftingoptimizer.unified.exec;

/**
 * What the last push of a {@link PushStep} handed to its provider, kept for the booking that follows it
 * (step 2): the copies taken, and the copies handed over when it threw (stranded), with how many of their
 * keys left the job. One receipt per step, {@link #reset} before each push; it allocates nothing.
 * <ul>
 *   <li>AE2's {@code pushPattern}: each copy is taken whole or not at all; a copy in flight when the
 *       provider threw is stranded with every key, as AE2 puts none back.</li>
 *   <li>A bulk push ({@code ProviderBulk}): what it delivered is taken; a throwing insert strands its
 *       copies with the keys it began to hand over, in key order.</li>
 * </ul>
 */
final class PushReceipt {
    private long taken;
    private long stranded;
    private int strandedKeys;
    /** What another mod asked of the job in the middle of a push ({@link PushScope}); kept from push to push. */
    private int asked = PushScope.NONE;
    /** Whether the provider refused another copy of the same inputs at the end of the push. */
    private boolean refused;
    /** The server tick of the push. */
    private long tick;

    /** No push yet: nothing taken, nothing stranded. */
    void reset() {
        taken = 0L;
        stranded = 0L;
        strandedKeys = 0;
    }

    /** A push in server tick {@code now} begins. */
    void begin(long now) {
        reset();
        refused = false;
        tick = now;
    }

    long tick() {
        return tick;
    }

    boolean refused() {
        return refused;
    }

    void refused(boolean now) {
        refused = now;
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

    /** A bulk push ended (or threw) having delivered {@code pushed} copies more and stranded {@code copies}. */
    void bulk(long pushed, long copies, int keys) {
        taken += pushed;
        stranded = copies;
        strandedKeys = keys;
    }

    /** Whether the job is to end now, and how ({@link PushScope#DONE}, {@link PushScope#CANCEL}). */
    int asked() {
        return asked;
    }

    void asked(int now) {
        asked = now;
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
