package com.syaru.ae2craftingoptimizer.v3.quantum;

import java.math.BigInteger;
import java.util.Objects;

/**
 * One consistent view of a CPU's v3 storage reservations and job counts.
 *
 * @param revision changes whenever a reservation, the capacity or a job's progress changes
 * @param physicalCapacity the storage the v3 jobs reserve from (their reservations plus what is free)
 * @param reservedBytes the exact bytes the v3 jobs reserve
 * @param availableBytes the exact free bytes
 * @param standardJobCount the v3 jobs ordered as ordinary crafts
 * @param bigJobCount the v3 jobs ordered as BigInteger orders
 */
public record CapacityView(long revision, BigInteger physicalCapacity, BigInteger reservedBytes,
        BigInteger availableBytes, int standardJobCount, int bigJobCount) {
    public CapacityView {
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
