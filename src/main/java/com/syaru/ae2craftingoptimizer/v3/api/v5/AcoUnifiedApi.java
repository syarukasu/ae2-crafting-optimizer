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

    /**
     * Why each live ACO job on {@code grid} does not go on, found when asked (server thread; nothing is recorded while jobs
     * run, and asking changes nothing). A step that can go on is not listed, so a job that runs may have no entry. What
     * holds a job up comes before the steps that only wait for their inputs.
     */
    default List<AcoStallDiagnostic<K>> diagnoseGrid(G grid) {
        return List.of();
    }

    /** {@link #diagnoseGrid} of the jobs on one CPU. */
    default List<AcoStallDiagnostic<K>> diagnoseCpu(G grid, int cpuSlotId) {
        return List.of();
    }

    /** {@link #diagnoseGrid} of one job; empty as well where the grid has no such ACO job. */
    default List<AcoStallDiagnostic<K>> diagnoseJob(G grid, UUID jobId) {
        return List.of();
    }

    AcoOutputLedger<K> createOutputLedger();
}
