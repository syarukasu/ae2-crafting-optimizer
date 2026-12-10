package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Atomic capacity and job-count view for one CPU or Quantum Computer.
 *
 * @param revision changes whenever a reservation, the capacity or a job's progress changes
 * @param physicalCapacity the storage the v3 jobs reserve from
 * @param reservedBytes the exact bytes the v3 jobs reserve
 * @param availableBytes the exact free bytes
 * @param standardJobCount the v3 jobs ordered as standard crafts
 * @param bigJobCount the v3 jobs ordered as BigInteger orders
 */
public record AcoClusterCapacitySnapshot(long revision, BigInteger physicalCapacity, BigInteger reservedBytes,
        BigInteger availableBytes, int standardJobCount, int bigJobCount) {
    public AcoClusterCapacitySnapshot {
        Objects.requireNonNull(physicalCapacity, "physicalCapacity");
        Objects.requireNonNull(reservedBytes, "reservedBytes");
        Objects.requireNonNull(availableBytes, "availableBytes");
        standardJobCount = Math.max(0, standardJobCount);
        bigJobCount = Math.max(0, bigJobCount);
    }

    public int totalJobCount() {
        return standardJobCount + bigJobCount;
    }

    public boolean isOverbooked() {
        return reservedBytes.compareTo(physicalCapacity) > 0;
    }
}
