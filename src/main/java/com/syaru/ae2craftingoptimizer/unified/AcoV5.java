package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoApiVersion;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoJobSnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoUnifiedApi;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import java.math.BigInteger;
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

    /** How many v3 jobs run on {@code cpu}: 0 or 1 (a v3 job takes the whole CPU). */
    public static int jobsOn(Object cpu) {
        return jobOn(cpu) == null ? 0 : 1;
    }

    /** The v3 job on {@code cpu}, or null. */
    public static AcoJobSnapshot jobOn(Object cpu) {
        UnifiedHost host = UnifiedSubmit.host(cpu);
        UnifiedJob job = host == null ? null : host.aco$slot().job();
        return job == null ? null : job.toSnapshot(AeUnifiedApi.now());
    }

    /** The key of a snapshot's {@code targetKeyId}, or null. */
    public static AEKey keyOf(int keyId) {
        return KeyIndex.GLOBAL.key(keyId);
    }
}
