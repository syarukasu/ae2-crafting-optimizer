package com.syaru.ae2craftingoptimizer.v3.api.v5;

import com.syaru.ae2craftingoptimizer.v3.quantum.CapacityView;
import java.math.BigInteger;
import java.util.Objects;

/**
 * API v5: the storage the ACO jobs of one CPU or quantum computer reserve, exact, and how many there
 * are. Read by AQE (and InsaneAE) by reflection through {@code AcoV5.clusterCapacity}.
 *
 * @param revision changes whenever a reservation, the capacity or a job's progress changes
 * @param physicalCapacity the storage ACO's jobs reserve from: their reservations plus the free
 *        storage the CPU reports (Advanced AE's own sub-CPUs are not part of it)
 * @param reservedBytes the exact bytes ACO's jobs reserve
 * @param availableBytes the exact free bytes
 * @param standardJobCount ACO jobs ordered as ordinary crafts
 * @param bigJobCount ACO jobs ordered as BigInteger orders
 */
public record AcoClusterCapacitySnapshot(long revision, BigInteger physicalCapacity, BigInteger reservedBytes,
        BigInteger availableBytes, int standardJobCount, int bigJobCount) {
    public AcoClusterCapacitySnapshot {
        Objects.requireNonNull(physicalCapacity, "physicalCapacity");
        Objects.requireNonNull(reservedBytes, "reservedBytes");
        Objects.requireNonNull(availableBytes, "availableBytes");
    }

    public static AcoClusterCapacitySnapshot fromView(final CapacityView view) {
        return new AcoClusterCapacitySnapshot(view.revision(), view.physicalCapacity(), view.reservedBytes(),
                view.availableBytes(), view.standardJobCount(), view.bigJobCount());
    }
}
