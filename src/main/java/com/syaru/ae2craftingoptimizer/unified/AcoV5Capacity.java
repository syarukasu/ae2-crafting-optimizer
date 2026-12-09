package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoCapacityContract;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoClusterCapacitySnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobReservation;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoV5Registry;
import com.syaru.ae2craftingoptimizer.v3.quantum.JobOrigin;
import com.syaru.ae2craftingoptimizer.v3.quantum.JobReservation;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Contract 2 of the v5 API: exact storage of CPUs and quantum computers. Physical capacity comes from
 * the providers add-ons register (AQE, CrazyAE); reservations and job counts come straight from the
 * {@code ClusterCapacityAccounting} of the CPU's {@code ClusterJobs}, the one ledger the engine books
 * every v3 job against. Server thread only.
 */
final class AcoV5Capacity implements AcoCapacityContract {
    private final AcoV5Registry registry;

    AcoV5Capacity(AcoV5Registry registry) {
        this.registry = registry;
    }

    @Override
    public void registerPhysicalProvider(PhysicalCapacityProvider provider) {
        registry.registerCapacityProvider(provider);
    }

    @Override
    public Optional<BigInteger> resolvePhysicalCapacity(Object cpuOrCluster) {
        return registry.resolvePhysicalCapacity(cpuOrCluster);
    }

    @Override
    public Optional<AcoClusterCapacitySnapshot> clusterCapacity(Object cpuOrCluster) {
        return Optional.ofNullable(AcoV5.clusterCapacity(cpuOrCluster));
    }

    @Override
    public Map<UUID, BigInteger> clusterReservations(Object cpuOrCluster) {
        return AcoV5.clusterReservations(cpuOrCluster);
    }

    @Override
    public List<AcoJobReservation> activeReservations(Object cpuOrCluster) {
        UnifiedHost host = UnifiedSubmit.host(cpuOrCluster);
        if (host == null) {
            return List.of();
        }
        ObjectArrayList<AcoJobReservation> out = new ObjectArrayList<>();
        for (JobReservation reservation : host.aco$jobs().engine().accounting().activeReservations()) {
            out.add(new AcoJobReservation(reservation.jobId(), reservation.subSlotId(),
                    reservation.origin() == JobOrigin.STANDARD_CRAFT, reservation.targetKeyId(),
                    reservation.reservedBytes(), reservation.remainingTarget()));
        }
        return Collections.unmodifiableList(out);
    }
}
