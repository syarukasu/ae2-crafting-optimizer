package com.syaru.ae2craftingoptimizer.v3.plan;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Exact {@code BigInteger}-native crafting planner supporting quantities up to {@code 10^1024} (M4-A).
 *
 * <p>Shares {@link BigCountTable} directly with network storage and job execution, aggregates
 * shared intermediate demand, detects crafting cycles, and preserves deterministic pattern order.
 * The bundled AE2-VM fork can either delegate to or emit the exact same {@link UnifiedPlan} model.
 */
public final class BigIntegerPlanner {

    private static final BigInteger BYTES_PER_TASK_OVERHEAD = BigInteger.valueOf(8L);

    private final PatternCatalog catalog;

    /**
     * Creates a planner backed by {@code catalog}.
     *
     * @param catalog pattern lookup catalog
     */
    public BigIntegerPlanner(final PatternCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    /**
     * Computes an exact crafting plan for {@code requestedAmount} of {@code targetKeyId}.
     *
     * @param networkStock current exact network inventory table (not mutated)
     * @param targetKeyId target output key ID
     * @param requestedAmount positive target amount up to {@code 10^1024}
     * @return unified plan ready for direct submission
     */
    public UnifiedPlan plan(
            final BigCountTable networkStock,
            final int targetKeyId,
            final BigInteger requestedAmount) {
        Objects.requireNonNull(networkStock, "networkStock");
        AmountMath.requirePositiveWithinLimit(requestedAmount, "requestedAmount");

        final PlanScratch scratch = new PlanScratch(networkStock);
        // Root target is always crafted rather than merely pulled from stock (matches AE2 behavior).
        craftKey(targetKeyId, requestedAmount, scratch);

        final List<PlannedTask> tasks = new ArrayList<>(scratch.patternExecutions().size());
        BigInteger totalBytes = BigInteger.ZERO;
        for (final Map.Entry<Integer, BigInteger> entry : scratch.patternExecutions().entrySet()) {
            final BigInteger execs = entry.getValue();
            tasks.add(new PlannedTask(entry.getKey(), execs));
            totalBytes = AmountMath.addSaturated(totalBytes, BYTES_PER_TASK_OVERHEAD);
            totalBytes = AmountMath.addSaturated(totalBytes, execs);
        }
        final BigInteger extractedBytes = sumTableSaturated(scratch.extracted());
        totalBytes = AmountMath.addSaturated(totalBytes, extractedBytes);

        final boolean incomplete = scratch.missing().nonZeroCount() > 0;
        final PlanHeader header = new PlanHeader(
                targetKeyId, requestedAmount, totalBytes, incomplete);
        return new UnifiedPlan(
                header, new PlanTables(scratch.extracted(), scratch.missing(), scratch.byproducts()), tasks);
    }

    private void satisfyDemand(
            final int keyId,
            final BigInteger demand,
            final PlanScratch scratch) {
        if (demand.signum() <= 0) {
            return;
        }
        // 1. Reuse already generated excess/byproducts first.
        BigInteger remaining = demand;
        final BigInteger fromByproduct = scratch.byproducts().subtractUpToBig(keyId, remaining);
        remaining = remaining.subtract(fromByproduct);
        if (remaining.signum() == 0) {
            return;
        }
        // 2. Consume existing network stock.
        final BigInteger fromStock = scratch.available().subtractUpToBig(keyId, remaining);
        if (fromStock.signum() > 0) {
            scratch.extracted().addBig(keyId, fromStock);
            remaining = remaining.subtract(fromStock);
        }
        if (remaining.signum() == 0) {
            return;
        }
        // 3. Craft the remainder.
        craftKey(keyId, remaining, scratch);
    }

    private void craftKey(
            final int keyId,
            final BigInteger neededOutput,
            final PlanScratch scratch) {
        if (!scratch.activeKeys().add(keyId)) {
            // Cycle detected: report as missing instead of recursing infinitely.
            scratch.missing().addBig(keyId, neededOutput);
            return;
        }
        try {
            final List<FlatPattern> candidates = this.catalog.patternsProducing(keyId);
            if (candidates.isEmpty()) {
                scratch.missing().addBig(keyId, neededOutput);
                return;
            }
            // Deterministic first matching pattern in AE2 priority/traversal order.
            final FlatPattern pattern = candidates.get(0);
            final long perExecOutput = outputAmountFor(pattern, keyId);
            if (perExecOutput <= 0L) {
                scratch.missing().addBig(keyId, neededOutput);
                return;
            }
            final BigInteger executions = AmountMath.ceilDiv(neededOutput, perExecOutput);

            // Expand inputs first so tasks record in bottom-up dependency order.
            for (int i = 0; i < pattern.inputCount(); i++) {
                final int inputKey = pattern.inputKeyId(i);
                final BigInteger inputNeed = AmountMath.multiplyExactWithinLimit(
                        executions, BigInteger.valueOf(pattern.inputPerExec(i)));
                satisfyDemand(inputKey, inputNeed, scratch);
            }

            // Record aggregated execution count for this pattern.
            final BigInteger prev = scratch.patternExecutions().get(pattern.patternId());
            final BigInteger updated = prev == null
                    ? executions
                    : AmountMath.addExactWithinLimit(prev, executions);
            scratch.patternExecutions().put(pattern.patternId(), updated);

            // Record excess primary output and secondary byproducts for downstream reuse.
            recordOutputs(pattern, executions, scratch);
            // Everything beyond the demanded amount stays available for downstream reuse.
            scratch.byproducts().trySubBig(keyId, neededOutput);
        } finally {
            scratch.activeKeys().remove(keyId);
        }
    }

    private static void recordOutputs(
            final FlatPattern pattern,
            final BigInteger executions,
            final PlanScratch scratch) {
        for (int i = 0; i < pattern.outputCount(); i++) {
            scratch.byproducts().addBig(pattern.outputKeyId(i), AmountMath.multiplyExactWithinLimit(
                    executions, BigInteger.valueOf(pattern.outputPerExec(i))));
        }
    }

    private static long outputAmountFor(final FlatPattern pattern, final int keyId) {
        long total = 0L;
        for (int i = 0; i < pattern.outputCount(); i++) {
            if (pattern.outputKeyId(i) == keyId) {
                total += pattern.outputPerExec(i);
            }
        }
        return total;
    }

    private static BigInteger sumTableSaturated(final BigCountTable table) {
        final BigInteger[] acc = new BigInteger[] {BigInteger.ZERO};
        table.forEachNonZero(id -> acc[0] = AmountMath.addSaturated(acc[0], table.getBig(id)));
        return acc[0];
    }
}
