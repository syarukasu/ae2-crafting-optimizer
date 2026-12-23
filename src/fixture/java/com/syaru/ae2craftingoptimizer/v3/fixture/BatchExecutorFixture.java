package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.core.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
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
 * (Watchdog hang prevention test) without any cap on pushes: busy providers, refused pairs and
 * zero-progress passes end the work, nothing else.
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
        testTrickleTargetNotCapped();
        testRefusalIsPerPatternBusyIsPerProvider();
        testSaturatedSiblingsLookedAtOnce();
    }

    /**
     * Issue #262 hang on the unified engine: one slow task whose provider takes one execution per call
     * while 50 sibling tasks before it have stock and only full or busy providers. Each sibling is looked
     * at (stock, energy, provider walk) once in the tick, then left out of the passes; the slow task's
     * provider is asked again while it takes, so it pushes every operation in its one step.
     */
    private static void testSaturatedSiblingsLookedAtOnce() {
        final int siblings = 50;
        final long ops = 100_000L;
        final FlatPattern[] patterns = new FlatPattern[siblings + 1];
        final UnifiedPlanBuilder builder = new UnifiedPlanBuilder(1, BigInteger.valueOf(ops));
        for (int i = 0; i <= siblings; i++) {
            patterns[i] = new FlatPattern(100 + i, FlatSide.of(new int[] {0}, new long[] {1L}),
                    FlatSide.of(new int[] {1}, new long[] {1L}), DispatchLane.SLOW_AE2);
            builder.addTask(100 + i, BigInteger.valueOf(ops));
        }
        final BigInteger stock = BigInteger.valueOf(ops * (siblings + 1));
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 8, builder.addExtracted(0, stock)
                .build(BigInteger.valueOf(ops), false), 0L);
        final int[] looks = new int[2];
        final BatchSink sink = new BatchSink() {
            @Override
            public List<ProviderBinding> providersFor(final int patternId) {
                return List.of(new ProviderBinding(patternId - 100, patternId, false, false));
            }

            @Override
            public boolean providerBusy(final ProviderBinding binding) {
                looks[0] += binding.providerId() == siblings ? 0 : 1;
                return binding.providerId() % 2 == 0 && binding.providerId() != siblings;
            }

            @Override
            public long queryFastCapacity(final ProviderBinding binding, final FlatPattern pat, final long maxBatch) {
                return 0L;
            }

            @Override
            public boolean pushFastBatch(final ProviderBinding binding, final FlatPattern pat, final long batchCount) {
                return false;
            }

            @Override
            public long slowInputsCover(final FlatPattern pat, final long max) {
                looks[1] += pat.patternId() == 100 + siblings ? 0 : 1;
                return max;
            }

            @Override
            public boolean slowInputsReady(final FlatPattern pat) {
                return true;
            }

            @Override
            public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
                return pat.patternId() == 100 + siblings;
            }

            @Override
            public long boundByEnergy(final FlatPattern pat, final long maxBatch) {
                return maxBatch;
            }

            @Override
            public boolean consumeEnergy(final FlatPattern pat, final long executedCount) {
                return true;
            }
        };
        final long start = System.nanoTime();
        final long pushed = new BatchExecutor(new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return patternId >= 100 && patternId <= 100 + siblings ? patterns[patternId - 100] : null;
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return Collections.emptyList();
            }
        }).executeTick(job, ops, sink, new WaitingBitMask());
        final long millis = (System.nanoTime() - start) / 1_000_000L;
        FixtureAssert.checkEquals(ops, pushed, "the slow task pushes every operation");
        FixtureAssert.checkEquals(siblings, looks[0], "each saturated sibling's provider is looked at once");
        FixtureAssert.checkEquals(siblings, looks[1], "each sibling's inputs are counted once");
        System.out.println("  unified engine, 50 saturated siblings, 100,000 one-execution pushes: " + millis
                + " ms, siblings looked at once");
    }

    /**
     * A fast target that takes one execution per push gets one push per pass for as long as it takes
     * them, as AE2's own loop pushes pass after pass: nothing caps pushes or passes, each pass spends an
     * operation, so the tick ends within the operation budget.
     */
    private static void testTrickleTargetNotCapped() {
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
            public boolean consumeEnergy(final FlatPattern pat, final long executedCount) {
                return true;
            }
        };
        final long pushed = new BatchExecutor(singleCatalog(pattern)).executeTick(
                job, 1_000_000L, trickle, new WaitingBitMask());
        FixtureAssert.checkEquals(1_000_000L, pushed, "one push per pass for the whole operation budget");
        FixtureAssert.checkEquals(1_000_000, pushes[0], "no cap on pushes per tick");
    }

    /**
     * One provider serves two patterns; its target is full for the first only. The refusal skips that
     * (provider, pattern) pair alone, so the second pattern still pushes; a busy provider is skipped as a
     * whole after one look.
     */
    private static void testRefusalIsPerPatternBusyIsPerProvider() {
        final FlatPattern full = new FlatPattern(
                40, FlatSide.of(new int[] {0}, new long[] {1L}), FlatSide.of(new int[] {1}, new long[] {1L}),
                DispatchLane.SLOW_AE2);
        final FlatPattern open = new FlatPattern(
                41, FlatSide.of(new int[] {2}, new long[] {1L}), FlatSide.of(new int[] {3}, new long[] {1L}),
                DispatchLane.SLOW_AE2);
        final PatternCatalog catalog = new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return patternId == 40 ? full : patternId == 41 ? open : null;
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return Collections.emptyList();
            }
        };
        final BigInteger execs = BigInteger.valueOf(10L);
        final UnifiedPlan plan = new UnifiedPlanBuilder(9, execs)
                .addExtracted(0, execs).addExtracted(2, execs).addTask(40, execs).addTask(41, execs)
                .build(execs, false);
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 3, plan, 0L);
        final int[] calls = new int[3];
        final boolean[] busy = new boolean[] {false};
        final BatchSink sink = new BatchSink() {
            @Override
            public List<ProviderBinding> providersFor(final int patternId) {
                // The same provider (identity 77) behind both patterns, one binding per pattern.
                return List.of(new ProviderBinding(patternId - 40, 77, false, false));
            }

            @Override
            public boolean providerBusy(final ProviderBinding binding) {
                calls[2]++;
                return busy[0];
            }

            @Override
            public long queryFastCapacity(final ProviderBinding binding, final FlatPattern pat, final long maxBatch) {
                return 0L;
            }

            @Override
            public boolean pushFastBatch(final ProviderBinding binding, final FlatPattern pat, final long batchCount) {
                return false;
            }

            @Override
            public boolean slowInputsReady(final FlatPattern pat) {
                return true;
            }

            @Override
            public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
                calls[pat.patternId() - 40]++;
                return pat.patternId() == 41;
            }

            @Override
            public long boundByEnergy(final FlatPattern pat, final long maxBatch) {
                return maxBatch;
            }

            @Override
            public boolean consumeEnergy(final FlatPattern pat, final long executedCount) {
                return true;
            }
        };
        final BatchExecutor executor = new BatchExecutor(catalog);
        final long pushed = executor.executeTick(job, 1_000L, sink, new WaitingBitMask());
        FixtureAssert.checkEquals(10L, pushed, "the open pattern pushes all 10 on the provider the full one refused");
        FixtureAssert.checkEquals(1, calls[0], "the refused pair is asked once in the tick");
        FixtureAssert.checkEquals(10, calls[1], "the other pattern is pushed every time");
        final UnifiedJob again = new UnifiedJob(UUID.randomUUID(), 4, plan, 0L);
        busy[0] = true;
        calls[0] = 0;
        calls[1] = 0;
        calls[2] = 0;
        FixtureAssert.checkEquals(0L, executor.executeTick(again, 1_000L, sink, new WaitingBitMask()),
                "a busy provider takes nothing");
        FixtureAssert.checkEquals(0, calls[0] + calls[1], "a busy provider is never pushed");
        FixtureAssert.checkEquals(1, calls[2], "and is looked at once for both patterns");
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
            public boolean consumeEnergy(final FlatPattern pat, final long executedCount) {
                return true;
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
            public boolean consumeEnergy(final FlatPattern pat, final long executedCount) {
                return true;
            }
        };

        final TickGuardState guard = new TickGuardState(64);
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
