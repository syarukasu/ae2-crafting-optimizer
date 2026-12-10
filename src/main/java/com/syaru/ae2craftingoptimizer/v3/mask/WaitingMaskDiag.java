package com.syaru.ae2craftingoptimizer.v3.mask;

/**
 * Diagnostic counters for {@link WaitingBitMask}, active only when {@code AcoFlags.ENABLE_DIAG} is true.
 */
public final class WaitingMaskDiag {

    private long totalQueries;
    private long blockedQueries;
    private long specialPassThroughs;
    private long falseNegatives;

    /** Records a dispatch check outcome. */
    public void recordQuery(final boolean dispatched, final boolean viaSpecialWaiter) {
        this.totalQueries++;
        if (!dispatched) {
            this.blockedQueries++;
        } else if (viaSpecialWaiter) {
            this.specialPassThroughs++;
        }
    }

    /** Records a verified false negative if an external oracle detects a missed CPU wake-up. */
    public void recordFalseNegative() {
        this.falseNegatives++;
    }

    public long totalQueries() {
        return this.totalQueries;
    }

    public long blockedQueries() {
        return this.blockedQueries;
    }

    public long specialPassThroughs() {
        return this.specialPassThroughs;
    }

    public long falseNegatives() {
        return this.falseNegatives;
    }
}
