package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.util.UUID;

/**
 * Outcome of submitting a {@link com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan} via {@link AcoUnifiedApi}.
 */
public final class AcoSubmitResult {

    /** Submission status codes. */
    public enum Status {
        ACCEPTED,
        INCOMPLETE_PLAN,
        NO_AVAILABLE_CPU,
        INSUFFICIENT_NETWORK_STOCK,
        AMOUNT_EXCEEDS_LIMIT
    }

    private final Status status;
    private final UUID jobId;

    private AcoSubmitResult(final Status status, final UUID jobId) {
        this.status = status;
        this.jobId = jobId;
    }

    public static AcoSubmitResult accepted(final UUID jobId) {
        return new AcoSubmitResult(Status.ACCEPTED, jobId);
    }

    public static AcoSubmitResult rejected(final Status reason) {
        if (reason == Status.ACCEPTED) {
            throw new IllegalArgumentException("Use accepted(jobId) for ACCEPTED");
        }
        return new AcoSubmitResult(reason, null);
    }

    public Status status() {
        return this.status;
    }

    public UUID jobIdOrNull() {
        return this.jobId;
    }

    public boolean isAccepted() {
        return this.status == Status.ACCEPTED;
    }
}
