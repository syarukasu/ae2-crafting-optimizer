package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.unified.exec.AddOns;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.v5.AcoV5Capacity;
import com.syaru.ae2craftingoptimizer.unified.v5.AeUnifiedApi;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoApiVersion;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchTargetSpi;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoCapacityContract;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoClusterCapacitySnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoOutputLedger;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlanView;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerPolicySpi;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoUnifiedApi;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoV5Registry;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Service holder of the four v5 contracts for every add-on (AQE, AE2 Machines, AAC, CrazyAE, AE2
 * Patterns, InsaneAE): 1 the unified job API ({@link #api()}), 2 exact capacity ({@link #capacity()}),
 * 3 batch targets and 4 planner policies (registered in {@link #registry()}). Soft dependencies look
 * this class up by name and check {@link #API_VERSION}. The methods that take a CPU take it as
 * {@code Object} (an AE2 CPU, an Advanced AE quantum computer or one of its sub-CPUs) so they can be
 * called without linking against either mod. Server thread only, registration at mod setup.
 */
public final class AcoV5 {
    public static final int API_VERSION = AcoApiVersion.API_VERSION;
    private static final AcoV5Registry REGISTRY = AddOns.registry();
    private static final AeUnifiedApi API = new AeUnifiedApi();
    private static final AcoCapacityContract CAPACITY = new AcoV5Capacity(REGISTRY);

    private AcoV5() {
    }

    public static AcoUnifiedApi<IGrid, AEKey> api() {
        return API;
    }

    /** Contract 2: exact physical capacity, reservations and job counts of a CPU. */
    public static AcoCapacityContract capacity() {
        return CAPACITY;
    }

    /** Where contracts 2 to 4 are registered: capacity providers, batch targets, planner policies. */
    public static AcoV5Registry registry() {
        return REGISTRY;
    }

    public static boolean isEnabled() {
        return true;
    }

    public static BigInteger maximumSupportedAmount() {
        return AcoApiVersion.MAX_AMOUNT;
    }

    /** Exact BigInteger plans and jobs are ACO's: add-ons hand them over instead of computing their own. */
    public static boolean ownsExactCalculation() {
        return true;
    }

    /**
     * Registers an exact crafting storage for CPUs whose own (long) count understates it, such as AQE's
     * quantum computers: the provider returns the free storage of a CPU it knows, else null.
     */
    public static void registerCapacityProvider(Function<Object, BigInteger> provider) {
        if (provider != null) {
            REGISTRY.registerCapacityProvider(provider::apply);
        }
    }

    /** Contract 3: a provider-owned target the v3 fast lane pushes whole batches to. */
    public static void registerBatchTarget(AcoBatchTargetSpi adapter) {
        REGISTRY.registerBatchTarget(adapter);
    }

    /** Contract 4: a policy that splits a demand between alternative patterns while planning. */
    public static void registerPlannerPolicy(AcoPlannerPolicySpi policy) {
        REGISTRY.registerPlannerPolicy(policy);
    }

    /** An exact, never throwing ledger of outputs owed to a requester. */
    public static AcoOutputLedger<AEKey> createOutputLedger() {
        return API.createOutputLedger();
    }

    /**
     * The exact bytes, simulation flag and pattern crafts of an AE2 crafting plan or an ACO plan; empty
     * for anything else. An ACO plan that was not finished (cancelled or stale) reads as a simulation: it cannot run.
     */
    public static Optional<AcoPlanView<?>> inspectPlan(Object craftingPlan) {
        return API.inspectPlan(craftingPlan);
    }

    /**
     * How many ACO orders {@code cpu} holds as v3 jobs (saved state not yet restored included): an AE2
     * CPU 0 or 1, a quantum computer any number. Standard crafts on the v3 engine are not counted: they
     * are the CPU's own jobs (an AE2 CPU's, or Advanced AE's sub-CPUs), as AE2 and add-ons count them.
     */
    public static int jobsOn(Object cpu) {
        UnifiedHost host = UnifiedHost.of(cpu);
        return host == null ? 0 : host.aco$jobs().orderCount();
    }

    /** The first v3 job on {@code cpu}, or null. */
    public static AcoJobSnapshot jobOn(Object cpu) {
        UnifiedHost host = UnifiedHost.of(cpu);
        UnifiedJob job = host == null ? null : host.aco$jobs().job();
        return job == null ? null : job.toSnapshot(RuntimeHost.now());
    }

    /** Every live v3 job on {@code cpu}, in submission order. */
    public static List<AcoJobSnapshot> jobSnapshotsOn(Object cpu) {
        UnifiedHost host = UnifiedHost.of(cpu);
        ObjectArrayList<AcoJobSnapshot> snapshots = new ObjectArrayList<>();
        if (host != null) {
            long now = RuntimeHost.now();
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
        return AcoV5Capacity.snapshot(cpu);
    }

    /**
     * The exact bytes each ACO order of {@code cpu} reserves, by job id, in submission order (empty if
     * none); a standard craft's storage is its sub-CPU's, as Advanced AE counts it.
     */
    public static Map<UUID, BigInteger> clusterReservations(Object cpu) {
        return AcoV5Capacity.reservations(cpu);
    }

    /** The key of a snapshot's {@code targetKeyId}, or null (an id of a server that stopped, its ids released). */
    public static AEKey keyOf(int keyId) {
        return keyId >= 0 && keyId < KeyIndex.GLOBAL.size() ? KeyIndex.GLOBAL.keyOf(keyId) : null;
    }
}
