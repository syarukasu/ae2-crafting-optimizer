package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;

/**
 * Per-tick structural guard preventing 180s Watchdog hangs on high-ops CPUs / Quantum Computers.
 *
 * <p>Enforces three hard invariants every tick:
 * <ol>
 *   <li>Same-tick negative cache: once a {@code (provider, target)} returns busy/rejected, it is
 *       skipped for the remainder of the tick with O(1) probe cost.</li>
 *   <li>Slow-path tick budget: caps {@code pushPattern} calls per tick regardless of how large
 *       a Quantum Computer's {@code ops} budget is.</li>
 *   <li>Zero-progress early termination enforced by {@link BatchExecutor}.</li>
 * </ol>
 */
public final class TickGuardState {

    private final long[] rejectedPairs;
    private final int defaultSlowPathBudget;
    private int rejectedCount;
    private int slowPathRemaining;
    private boolean budgetExhausted;
    private int passesRemaining;

    /** Creates a reusable per-tick guard with default capacities from {@link AcoFlags}. */
    public TickGuardState() {
        this(AcoFlags.NEGATIVE_CACHE_CAPACITY, AcoFlags.SLOW_PATH_TICK_BUDGET);
    }

    /**
     * Creates a reusable per-tick guard with explicit capacities (useful for tests).
     *
     * @param negativeCacheCapacity positive slot count for rejected pairs
     * @param slowPathBudget positive slow-path calls allowed per tick
     */
    public TickGuardState(final int negativeCacheCapacity, final int slowPathBudget) {
        this.rejectedPairs = new long[Math.max(16, negativeCacheCapacity)];
        this.defaultSlowPathBudget = Math.max(1, slowPathBudget);
        this.rejectedCount = 0;
        this.slowPathRemaining = this.defaultSlowPathBudget;
        this.budgetExhausted = false;
        this.passesRemaining = AcoFlags.PASS_TICK_BUDGET;
    }

    /** Resets the guard at the start of each CPU tick using its configured budget. */
    public void resetForTick() {
        this.rejectedCount = 0;
        this.slowPathRemaining = this.defaultSlowPathBudget;
        this.budgetExhausted = false;
        this.passesRemaining = AcoFlags.PASS_TICK_BUDGET;
    }

    /**
     * Starts one more executor pass over a job's tasks in this tick.
     *
     * @return {@code true} if allowed, {@code false} once {@link AcoFlags#PASS_TICK_BUDGET} passes ran
     */
    public boolean tryBeginPass() {
        if (this.passesRemaining <= 0) {
            return false;
        }
        this.passesRemaining--;
        return true;
    }

    /**
     * Checks whether {@code pairKey} has already rejected a push in the current tick.
     *
     * @param pairKey packed {@code (providerId, targetId)}
     * @return {@code true} if cached as rejected
     */
    public boolean isRejected(final long pairKey) {
        for (int i = 0; i < this.rejectedCount; i++) {
            if (this.rejectedPairs[i] == pairKey) {
                return true;
            }
        }
        return false;
    }

    /**
     * Marks {@code pairKey} as busy/rejected for the remainder of the current tick.
     *
     * @param pairKey packed {@code (providerId, targetId)}
     */
    public void markRejected(final long pairKey) {
        if (isRejected(pairKey)) {
            return;
        }
        if (this.rejectedCount < this.rejectedPairs.length) {
            this.rejectedPairs[this.rejectedCount++] = pairKey;
        }
    }

    /**
     * Attempts to consume one slow-path call from this tick's safety budget.
     *
     * @return {@code true} if allowed, {@code false} if budget exhausted (must yield tick)
     */
    public boolean tryConsumeSlowPathBudget() {
        if (this.slowPathRemaining <= 0) {
            this.budgetExhausted = true;
            return false;
        }
        this.slowPathRemaining--;
        if (this.slowPathRemaining == 0) {
            this.budgetExhausted = true;
        }
        return true;
    }

    /**
     * Charges {@code calls} slow-path calls made without asking first, as a whole pass reports them.
     *
     * @param calls non-negative call count
     */
    public void consumeSlowPathBudget(final int calls) {
        this.slowPathRemaining = Math.max(0, this.slowPathRemaining - Math.max(0, calls));
        if (this.slowPathRemaining == 0) {
            this.budgetExhausted = true;
        }
    }

    /** Slow-path calls this tick still allows. */
    public int slowPathRemaining() {
        return this.slowPathRemaining;
    }

    public boolean isSlowPathBudgetExhausted() {
        return this.budgetExhausted;
    }

    public int rejectedPairCount() {
        return this.rejectedCount;
    }
}
