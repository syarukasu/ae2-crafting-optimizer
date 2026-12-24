package com.syaru.ae2craftingoptimizer.unified.exec;

import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;

/**
 * The slow-lane push a provider is being called for. Another mod's hook in the provider's {@code pushPattern} may end the
 * job of a CPU there and then (a card that completes a craft whose outputs never come back): the job being pushed is not
 * ended under its own push, which still has to book what the provider took, but as soon as the push is booked ({@link
 * JobSink#asked}). Any other job ends at once. Server thread only; pushes do not nest but through another mod, whose
 * inner push then stands for itself.
 */
public final class PushScope {
    /** Nothing asked. */
    public static final int NONE = 0;
    /** The job is to end as done. */
    public static final int DONE = 1;
    /** The job is to end as cancelled. */
    static final int CANCEL = 2;
    private static PushScope current;
    private final PushScope outer;
    private final UnifiedJob job;
    private final int patternId;
    private final PushReceipt receipt;
    private int asked;

    private PushScope(PushScope outer, UnifiedJob job, int patternId, PushReceipt receipt) {
        this.outer = outer;
        this.job = job;
        this.patternId = patternId;
        this.receipt = receipt;
    }

    /** A push of {@code patternId} for {@code job} begins, booked in {@code receipt}. */
    static PushScope enter(UnifiedJob job, int patternId, PushReceipt receipt) {
        current = new PushScope(current, job, patternId, receipt);
        return current;
    }

    /** The push of {@code scope} ended; what was asked of its job meanwhile. */
    static int leave(PushScope scope) {
        current = scope.outer;
        return scope.asked;
    }

    /** Whether {@code job} is being pushed: it then ends after the push, done ({@code success}) or cancelled. */
    public static boolean defers(UnifiedJob job, boolean success) {
        PushScope scope = of(job);
        if (scope == null) {
            return false;
        }
        if (scope.asked == NONE) {
            scope.asked = success ? DONE : CANCEL;
        }
        return true;
    }

    /** The copies of {@code patternId} the provider took so far in the push under way for {@code job}. */
    public static long taken(UnifiedJob job, int patternId) {
        PushScope scope = of(job);
        return scope == null || scope.patternId != patternId ? 0L : scope.receipt.taken();
    }

    private static PushScope of(UnifiedJob job) {
        PushScope scope = current;
        while (scope != null && scope.job != job) {
            scope = scope.outer;
        }
        return scope;
    }
}
