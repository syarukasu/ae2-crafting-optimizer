package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable context passed from ACO's unified executor into {@link AcoBatchTargetSpi}.
 *
 * @param transactionId a fresh id for this batch
 * @param level the level of the CPU's grid
 * @param provider the crafting provider the batch goes to
 * @param pattern the pattern details
 * @param target the adapter's provider-owned target, or null
 * @param offeredExecutions how many executions ACO offers, positive
 */
public record AcoBatchRequest(UUID transactionId, Object level, Object provider, Object pattern, Object target,
        BigInteger offeredExecutions) {
    public AcoBatchRequest {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(pattern, "pattern");
        AcoAmounts.positive(offeredExecutions, "offeredExecutions");
    }
}
