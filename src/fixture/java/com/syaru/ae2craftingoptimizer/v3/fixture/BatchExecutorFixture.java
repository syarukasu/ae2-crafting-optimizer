package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.exec.TickGuardState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Verifies N-way batch compression from {@code 10^1000} remaining executions and guarantees
 * that 1,000,000-ops Quantum Computer ticks with stalled/full targets terminate immediately
 * (Watchdog hang prevention test).
 */
public final class BatchExecutorFixture {

    private BatchExecutorFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("BatchExecutorFixture: PASS");
    }

    public static void runAll() {
        testFastBatchCompressionFromHugeJob();
        testHighOpsFullProviderWatchdogGuard();
        testTrickleTargetPassCap();
    }

    /**
     * A fast target that takes one execution per push must not turn 1,000,000 ops into 1,000,000
     * passes: the per-tick pass cap ends the tick (audit addition to the core's watchdog guard).
     */
    private static void testTrickleTargetPassCap() {
        final FlatPattern pattern = new FlatPattern(
                30, FlatSide.of(new int[] {0}, new long[] {1L}), FlatSide.of(new int[] {1}, new long[] {1L}),
                DispatchLane.FAST_BATCH);
        final BigInteger execs = BigInteger.TEN.pow(30);
        final UnifiedPlan plan = new UnifiedPlanBuilder(1, execs)
                .addExtracted(0, execs).addTask(30, execs).build(execs, false);
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 7, plan, 0L);
        final int[] pushes = new int[] {0};
        final BatchSink trickle = new BatchSink() {
            @Override
            public List<ProviderBinding> providersFor(final int patternId) {
                return List.of(new ProviderBinding(5, 50, true, false));
            }

            @Override
            public long queryFastCapacity(final ProviderBinding binding, final FlatPattern pat, final long maxBatch) {
                return 1L;
            }

            @Override
            public boolean pushFastBatch(final ProviderBinding binding, final FlatPattern pat, final long batchCount) {
                pushes[0]++;
                return true;
            }

            @Override
            public boolean slowInputsReady(final FlatPattern pat) {
                return true;
            }

            @Override
            public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
                throw new AssertionError("Should not hit slow path");
            }

            @Override
            public long boundByEnergy(final FlatPattern pat, final long maxBatch) {
                return maxBatch;
            }

            @Override
            public void consumeEnergy(final FlatPattern pat, final long executedCount) {
                // no-op
            }
        };
        final long pushed = new BatchExecutor(singleCatalog(pattern)).executeTick(
                job, 1_000_000L, trickle, new WaitingBitMask());
        FixtureAssert.checkEquals((long) AcoFlags.PASS_TICK_BUDGET, pushed, "one push per pass, passes capped");
        FixtureAssert.checkEquals(AcoFlags.PASS_TICK_BUDGET, pushes[0], "pushes capped per tick");
    }

    private static void testFastBatchCompressionFromHugeJob() {
        final FlatPattern pattern = new FlatPattern(
                10, FlatSide.of(new int[] {0}, new long[] {3L}), FlatSide.of(new int[] {1}, new long[] {1L}),
                DispatchLane.FAST_BATCH);
        final PatternCatalog catalog = singleCatalog(pattern);

        final BigInteger hugeExecs = BigInteger.TEN.pow(500);
        final UnifiedPlan plan = new UnifiedPlanBuilder(1, hugeExecs)
                .addExtracted(0, hugeExecs.multiply(BigInteger.valueOf(3L)))
                .addTask(10, hugeExecs)
                .build(hugeExecs, false);

        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 0, plan, 0L);
        final WaitingBitMask mask = new WaitingBitMask();
        final int[] fastPushCalls = new int[] {0};

        final BatchSink sink = new BatchSink() {
            @Override
            public List<ProviderBinding> providersFor(final int patternId) {
                return List.of(new ProviderBinding(1, 100, true, false));
            }

            @Override
            public long queryFastCapacity(
                    final ProviderBinding binding, final FlatPattern pat, final long maxBatch) {
                return Math.min(maxBatch, 5_000L);
            }

            @Override
            public boolean pushFastBatch(
                    final ProviderBinding binding, final FlatPattern pat, final long batchCount) {
                fastPushCalls[0]++;
                return true;
            }

            @Override
            public boolean slowInputsReady(final FlatPattern pat) {
                return true;
            }

            @Override
            public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
                throw new AssertionError("Should not hit slow path");
            }

            @Override
            public long boundByEnergy(final FlatPattern pat, final long maxBatch) {
                return maxBatch;
            }

            @Override
            public void consumeEnergy(final FlatPattern pat, final long executedCount) {
                // no-op in fixture
            }
        };

        final BatchExecutor executor = new BatchExecutor(catalog);
        final long pushed = executor.executeTick(job, 10_000L, sink, mask);
        FixtureAssert.checkEquals(10_000L, pushed, "10,000 ops fulfilled");
        FixtureAssert.checkEquals(2, fastPushCalls[0], "compressed 10,000 ops into 2 bulk pushes");
        FixtureAssert.checkEquals(
                hugeExecs.subtract(BigInteger.valueOf(10_000L)),
                job.tasks().get(0).remainingExecutions(),
                "exact BigInteger remaining decremented");
        FixtureAssert.check(mask.isWaited(1), "expected output registered in wait mask");
    }

    private static void testHighOpsFullProviderWatchdogGuard() {
        final FlatPattern slowPattern = new FlatPattern(
                20, FlatSide.of(new int[] {0}, new long[] {1L}), FlatSide.of(new int[] {1}, new long[] {1L}),
                DispatchLane.SLOW_AE2);
        final PatternCatalog catalog = singleCatalog(slowPattern);

        final BigInteger execs = BigInteger.valueOf(1_000_000L);
        final UnifiedPlan plan = new UnifiedPlanBuilder(1, execs)
                .addExtracted(0, execs)
                .addTask(20, execs)
                .build(execs, false);
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 99, plan, 0L);
        final WaitingBitMask mask = new WaitingBitMask();
        final int[] slowCalls = new int[] {0};

        // Simulate 4 full/stalled providers rejecting every pushPattern call
        final List<ProviderBinding> fullProviders = List.of(
                new ProviderBinding(1, 10, false, false),
                new ProviderBinding(2, 20, false, false),
                new ProviderBinding(3, 30, false, false),
                new ProviderBinding(4, 40, false, false));

        final BatchSink stalledSink = new BatchSink() {
            @Override
            public List<ProviderBinding> providersFor(final int patternId) {
                return fullProviders;
            }

            @Override
            public long queryFastCapacity(
                    final ProviderBinding binding, final FlatPattern pat, final long maxBatch) {
                return 0L;
            }

            @Override
            public boolean pushFastBatch(
                    final ProviderBinding binding, final FlatPattern pat, final long batchCount) {
                return false;
            }

            @Override
            public boolean slowInputsReady(final FlatPattern pat) {
                return true;
            }

            @Override
            public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
                slowCalls[0]++;
                return false;
            }

            @Override
            public long boundByEnergy(final FlatPattern pat, final long maxBatch) {
                return maxBatch;
            }

            @Override
            public void consumeEnergy(final FlatPattern pat, final long executedCount) {
                // no-op
            }
        };

        final TickGuardState guard = new TickGuardState(64, 16);
        final BatchExecutor executor = new BatchExecutor(catalog, guard);
        final long pushed = executor.executeTick(job, 1_000_000L, stalledSink, mask);

        FixtureAssert.checkEquals(0L, pushed, "0 pushed when all providers full");
        FixtureAssert.checkEquals(
                4,
                slowCalls[0],
                "1,000,000 ops cut off after probing each stalled provider exactly once");
        FixtureAssert.checkEquals(
                -1L,
                job.tasks().get(0).blockedInventoryVersion(),
                "full provider must NOT mark task as inventory-blocked");
    }

    private static PatternCatalog singleCatalog(final FlatPattern pattern) {
        return new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return patternId == pattern.patternId() ? pattern : null;
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return keyId == pattern.primaryOutputKeyId()
                        ? List.of(pattern)
                        : Collections.emptyList();
            }
        };
    }
}
