package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import java.math.BigInteger;

/**
 * One craft step in a {@link UnifiedPlan} with exact execution count up to {@code 10^1024}.
 */
public final class PlannedTask {

    private final int patternId;
    private final BigInteger executions;
    private final SlotTakes takes;

    /**
     * Creates a validated planned task.
     *
     * @param patternId dense pattern ID
     * @param executions positive execution count within {@code 10^1024}
     */
    public PlannedTask(final int patternId, final BigInteger executions) {
        this(patternId, executions, null);
    }

    /**
     * Creates a validated planned task whose slots take what {@code takes} says (null: as AE2's CPU chooses).
     *
     * @param patternId dense pattern ID
     * @param executions positive execution count within {@code 10^1024}
     * @param takes what its crafts take in all, per slot and key, or null
     */
    public PlannedTask(final int patternId, final BigInteger executions, final SlotTakes takes) {
        this.patternId = patternId;
        this.executions = AmountMath.requirePositiveWithinLimit(executions, "executions");
        this.takes = takes;
    }

    /** What the task's crafts take in all, per slot and key, or null where the plan did not say. */
    public SlotTakes takes() {
        return this.takes;
    }

    public int patternId() {
        return this.patternId;
    }

    public BigInteger executions() {
        return this.executions;
    }
}
