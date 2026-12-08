package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import java.math.BigInteger;

/**
 * Immutable summary header of a {@link UnifiedPlan}.
 */
public final class PlanHeader {

    private final int targetKeyId;
    private final BigInteger requestedAmount;
    private final BigInteger bytesRequired;
    private final boolean simulationOnly;

    /**
     * Creates a plan header.
     *
     * @param targetKeyId requested output key ID
     * @param requestedAmount requested quantity up to {@code 10^1024}
     * @param bytesRequired total crafting storage bytes required up to {@code 10^1024}
     * @param simulationOnly {@code true} if missing ingredients prevented full planning
     */
    public PlanHeader(
            final int targetKeyId,
            final BigInteger requestedAmount,
            final BigInteger bytesRequired,
            final boolean simulationOnly) {
        this.targetKeyId = targetKeyId;
        this.requestedAmount = AmountMath.requirePositiveWithinLimit(
                requestedAmount, "requestedAmount");
        this.bytesRequired = AmountMath.requireNonNegativeWithinLimit(
                bytesRequired, "bytesRequired");
        this.simulationOnly = simulationOnly;
    }

    public int targetKeyId() {
        return this.targetKeyId;
    }

    public BigInteger requestedAmount() {
        return this.requestedAmount;
    }

    public BigInteger bytesRequired() {
        return this.bytesRequired;
    }

    public boolean simulationOnly() {
        return this.simulationOnly;
    }
}
