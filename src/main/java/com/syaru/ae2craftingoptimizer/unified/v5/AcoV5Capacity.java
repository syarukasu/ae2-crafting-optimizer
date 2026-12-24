package com.syaru.ae2craftingoptimizer.unified.v5;

import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoCapacityContract;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoClusterCapacitySnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobReservation;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoV5Registry;
import com.syaru.ae2craftingoptimizer.v3.quantum.CapacityView;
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
public final class AcoV5Capacity implements AcoCapacityContract {
    private final AcoV5Registry registry;

    public AcoV5Capacity(AcoV5Registry registry) {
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
        return Optional.ofNullable(snapshot(cpuOrCluster));
    }

    @Override
    public Map<UUID, BigInteger> clusterReservations(Object cpuOrCluster) {
        return reservations(cpuOrCluster);
    }

    @Override
    public List<AcoJobReservation> activeReservations(Object cpuOrCluster) {
        UnifiedHost host = UnifiedHost.of(cpuOrCluster);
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

    /** The storage the v3 jobs of {@code cpu} reserve, and how many there are; null for a CPU that runs no v3 jobs. */
    public static AcoClusterCapacitySnapshot snapshot(Object cpu) {
        UnifiedHost host = UnifiedHost.of(cpu);
        if (host == null) {
            return null;
        }
        CapacityView view = host.aco$jobs().engine().capacityView();
        return new AcoClusterCapacitySnapshot(view.revision(), view.physicalCapacity(), view.reservedBytes(),
                view.availableBytes(), view.standardJobCount(), view.bigJobCount());
    }

    /** The exact bytes each ACO order of {@code cpu} reserves, by job id, in submission order (empty if none). */
    public static Map<UUID, BigInteger> reservations(Object cpu) {
        UnifiedHost host = UnifiedHost.of(cpu);
        return host == null ? Map.of() : host.aco$jobs().engine().accounting().exportOrderReservationMap();
    }
}
