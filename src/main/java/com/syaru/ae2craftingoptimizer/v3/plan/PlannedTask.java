package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import java.math.BigInteger;

/**
 * One craft step in a {@link UnifiedPlan} with exact execution count up to {@code 10^1024}.
 */
public final class PlannedTask {

    private final int patternId;
    private final BigInteger executions;

    /**
     * Creates a validated planned task.
     *
     * @param patternId dense pattern ID
     * @param executions positive execution count within {@code 10^1024}
     */
    public PlannedTask(final int patternId, final BigInteger executions) {
        this.patternId = patternId;
        this.executions = AmountMath.requirePositiveWithinLimit(executions, "executions");
    }

    public int patternId() {
        return this.patternId;
    }

    public BigInteger executions() {
        return this.executions;
    }
}
