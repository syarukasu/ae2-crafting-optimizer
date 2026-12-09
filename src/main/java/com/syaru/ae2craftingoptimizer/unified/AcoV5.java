package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoApiVersion;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoClusterCapacitySnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoUnifiedApi;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Service holder of the ACO v5 API for soft dependencies (AQE, InsaneAE): look this class up by name,
 * check {@link #API_VERSION}, then call {@link #api()}. The methods that take a CPU take it as
 * {@code Object} (an AE2 CPU, an Advanced AE quantum computer or one of its sub-CPUs) so they can be
 * called without linking against either mod. Server thread only.
 */
public final class AcoV5 {
    public static final int API_VERSION = AcoApiVersion.API_VERSION;
    private static final AeUnifiedApi API = new AeUnifiedApi();
    private static final CopyOnWriteArrayList<Function<Object, BigInteger>> CAPACITIES =
            new CopyOnWriteArrayList<>();

    private AcoV5() {
    }

    public static AcoUnifiedApi<IGrid, AEKey> api() {
        return API;
    }

    /**
     * Registers an exact crafting storage for CPUs whose own (long) count understates it, such as AQE's
     * quantum computers: the provider returns the free storage of a CPU it knows, else null.
     */
    public static void registerCapacityProvider(Function<Object, BigInteger> provider) {
        CAPACITIES.addIfAbsent(provider);
    }

    static BigInteger capacityOf(Object cpu) {
        for (Function<Object, BigInteger> provider : CAPACITIES) {
            BigInteger capacity = provider.apply(cpu);
            if (capacity != null) {
                return capacity;
            }
        }
        return null;
    }

    /**
     * How many ACO orders {@code cpu} holds as v3 jobs (saved state not yet restored included): an AE2
     * CPU 0 or 1, a quantum computer any number. Standard crafts on the v3 engine are not counted: they
     * are the CPU's own jobs (an AE2 CPU's, or Advanced AE's sub-CPUs), as AE2 and add-ons count them.
     */
    public static int jobsOn(Object cpu) {
        UnifiedHost host = UnifiedSubmit.host(cpu);
        return host == null ? 0 : host.aco$jobs().orderCount();
    }

    /** The first v3 job on {@code cpu}, or null. */
    public static AcoJobSnapshot jobOn(Object cpu) {
        UnifiedHost host = UnifiedSubmit.host(cpu);
        UnifiedJob job = host == null ? null : host.aco$jobs().job();
        return job == null ? null : job.toSnapshot(AeUnifiedApi.now());
    }

    /** Every live v3 job on {@code cpu}, in submission order. */
    public static List<AcoJobSnapshot> jobSnapshotsOn(Object cpu) {
        UnifiedHost host = UnifiedSubmit.host(cpu);
        ObjectArrayList<AcoJobSnapshot> snapshots = new ObjectArrayList<>();
        if (host != null) {
            long now = AeUnifiedApi.now();
            for (UnifiedJob job : host.aco$jobs().jobs()) {
                snapshots.add(job.toSnapshot(now));
            }
        }
        return snapshots;
    }

    /**
     * The storage the v3 jobs of {@code cpu} reserve, exact, and how many there are; null for a CPU that
     * runs no v3 jobs. AQE merges it with its own sub-CPUs.
     */
    public static AcoClusterCapacitySnapshot clusterCapacity(Object cpu) {
        UnifiedHost host = UnifiedSubmit.host(cpu);
        return host == null ? null : AcoClusterCapacitySnapshot.fromView(host.aco$jobs().engine().capacityView());
    }

    /**
     * The exact bytes each ACO order of {@code cpu} reserves, by job id, in submission order (empty if
     * none); a standard craft's storage is its sub-CPU's, as Advanced AE counts it.
     */
    public static Map<UUID, BigInteger> clusterReservations(Object cpu) {
        UnifiedHost host = UnifiedSubmit.host(cpu);
        return host == null ? Map.of() : host.aco$jobs().engine().accounting().exportOrderReservationMap();
    }

    /** The key of a snapshot's {@code targetKeyId}, or null. */
    public static AEKey keyOf(int keyId) {
        return KeyIndex.GLOBAL.key(keyId);
    }
}
