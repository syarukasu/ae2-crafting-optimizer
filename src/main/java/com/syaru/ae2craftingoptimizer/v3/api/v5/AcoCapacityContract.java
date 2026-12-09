package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Contract 2 of 4: Bidirectional Exact BigInteger Capacity Contract. */
public interface AcoCapacityContract {

    void registerPhysicalProvider(PhysicalCapacityProvider provider);

    Optional<BigInteger> resolvePhysicalCapacity(Object cpuOrCluster);

    Optional<AcoClusterCapacitySnapshot> clusterCapacity(Object cpuOrCluster);

    Map<UUID, BigInteger> clusterReservations(Object cpuOrCluster);

    List<AcoJobReservation> activeReservations(Object cpuOrCluster);

    @FunctionalInterface
    interface PhysicalCapacityProvider {
        BigInteger physicalCapacityOf(Object cpuOrCluster);
    }
}
