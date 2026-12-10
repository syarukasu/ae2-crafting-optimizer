package com.syaru.ae2craftingoptimizer.v3.api.v5;

import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import java.math.BigInteger;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Contract 1 of 4: Unified Job, Async BigInteger Planning, Limit Query, and Output Ledger API. */
public interface AcoUnifiedApi<G, K> {

    default int apiVersion() {
        return AcoApiVersion.API_VERSION;
    }

    default boolean isEnabled() {
        return true;
    }

    default BigInteger maxAmount() {
        return AcoApiVersion.MAX_AMOUNT;
    }

    default BigInteger maximumSupportedAmount() {
        return AcoApiVersion.MAX_AMOUNT;
    }

    default boolean ownsExactCalculation() {
        return true;
    }

    CompletableFuture<UnifiedPlan> plan(G grid, K key, BigInteger amount);

    Optional<AcoPlanView<?>> inspectPlan(Object craftingPlan);

    AcoSubmitResult submit(G grid, UnifiedPlan plan, int targetCpuSlotId);

    List<AcoJobSnapshot> snapshotGrid(G grid);

    List<AcoJobSnapshot> snapshotCpu(G grid, int cpuSlotId);

    boolean cancel(G grid, UUID jobId);

    AcoOutputLedger<K> createOutputLedger();
}
