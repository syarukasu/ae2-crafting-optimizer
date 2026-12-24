package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One step of a live ACO job that does not go on now, as it was when asked.
 *
 * @param <K> the key type
 * @param jobId the job's id
 * @param cpuSlotId the CPU's slot id
 * @param targetKey what the job makes in the end; null for a key no longer known
 * @param waitingKey what the step is held up on: the input lacking ({@code WAITING_INPUT}), the output not back ({@code
 *     WAITING_OUTPUT}), the job's target ({@code PAUSED}, a CPU that is off), else what the step's pattern makes
 * @param remaining the crafts the step has left; for {@code WAITING_OUTPUT} the amount awaited, for the whole job what is
 *     left of its target
 * @param reason why
 * @param locations the providers the reason is about, each with the blocks it pushes into; empty where none is
 */
public record AcoStallDiagnostic<K>(UUID jobId, int cpuSlotId, K targetKey, K waitingKey, BigInteger remaining,
        AcoStallReason reason, List<AcoBlockTarget> locations) {

    public AcoStallDiagnostic {
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(remaining, "remaining");
        Objects.requireNonNull(reason, "reason");
        locations = List.copyOf(locations);
    }
}
