package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Locked batch preparation payload returned before ACO consumes CPU stock and calls commit.
 *
 * @param transactionId the request's transaction id
 * @param acceptedExecutions how many executions the target accepts, positive
 * @param payloadDigest a digest the commit and receipts must match
 * @param aggregateInputs the batch's whole inputs by key
 * @param aggregateExpectedOutputs the batch's whole outputs by key
 * @param adapterData the adapter's own data for the commit, or null
 */
public record AcoBatchPreparation(UUID transactionId, BigInteger acceptedExecutions, String payloadDigest,
        Map<Object, BigInteger> aggregateInputs, Map<Object, BigInteger> aggregateExpectedOutputs,
        Object adapterData) {
    public AcoBatchPreparation {
        Objects.requireNonNull(transactionId, "transactionId");
        AcoAmounts.positive(acceptedExecutions, "acceptedExecutions");
        Objects.requireNonNull(payloadDigest, "payloadDigest");
        aggregateInputs = AcoAmounts.positiveEntries(aggregateInputs);
        aggregateExpectedOutputs = AcoAmounts.positiveEntries(aggregateExpectedOutputs);
    }
}
