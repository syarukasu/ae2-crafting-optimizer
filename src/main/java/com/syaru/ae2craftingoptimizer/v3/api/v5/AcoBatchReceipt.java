package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable transaction receipt reported by {@link AcoBatchTargetSpi}.
 *
 * @param transactionId the batch's transaction id
 * @param payloadDigest the digest the preparation fixed
 * @param state where the batch stands
 * @param readyOutputs outputs already made (informational: they still reach ACO through the network)
 * @param diagnosticReason a reason for logs, empty when none
 */
public record AcoBatchReceipt(UUID transactionId, String payloadDigest, State state,
        Map<Object, BigInteger> readyOutputs, String diagnosticReason) {

    public enum State {
        RUNNING,
        READY,
        DELIVERED,
        CANCELLED,
        QUARANTINED
    }

    public AcoBatchReceipt {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(payloadDigest, "payloadDigest");
        Objects.requireNonNull(state, "state");
        readyOutputs = AcoAmounts.positiveEntries(readyOutputs);
        diagnosticReason = Objects.requireNonNullElse(diagnosticReason, "");
    }
}
