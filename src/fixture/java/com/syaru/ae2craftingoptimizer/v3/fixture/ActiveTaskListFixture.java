package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The executor's active task list: at the original coprocessor setting ({@code Integer.MAX_VALUE - 1}
 * operations, nothing capped) a full task is visited once in the tick and costs nothing in the passes
 * after it, while the one progressing task still pushes every execution; a waiting task whose input
 * arrives within the tick is still pushed in it.
 */
public final class ActiveTaskListFixture {
    private static final long OPS = Integer.MAX_VALUE - 1L;

    private ActiveTaskListFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("ActiveTaskListFixture: PASS");
    }

    public static void runAll() {
        FixtureAssert.checkEquals(2_147_483_646L, OPS, "the original coprocessor operation budget");
        testFullTasksCostNothingAfterTheFirstPass();
        testInputArrivingMidTickWakesWaitingTask();
        testOnlySuppliedWaitersComeBack();
    }

    /**
     * 50 full tasks (25 fast-lane targets with no capacity, 25 slow-lane pushes refused) beside one task
     * that pushes one execution a pass for 200,000 passes. Every full task is visited in the first pass
     * only; each later pass visits the progressing task alone.
     */
    private static void testFullTasksCostNothingAfterTheFirstPass() {
        final int full = 50;
        final long progressing = 200_000L;
        final Map<Integer, FlatPattern> patterns = new HashMap<>();
        final UnifiedPlanBuilder builder = new UnifiedPlanBuilder(1, BigInteger.valueOf(progressing));
        patterns.put(100, pattern(100, 0, DispatchLane.SLOW_AE2));
        builder.addTask(100, BigInteger.valueOf(progressing));
        for (int i = 1; i <= full; i++) {
            patterns.put(100 + i, pattern(100 + i, 0, i % 2 == 0 ? DispatchLane.SLOW_AE2 : DispatchLane.FAST_BATCH));
            builder.addTask(100 + i, BigInteger.valueOf(1_000L));
        }
        final BigInteger stock = BigInteger.valueOf(progressing + full * 1_000L);
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 11, builder.addExtracted(0, stock)
                .build(BigInteger.valueOf(progressing), false), 0L);
        final int[] fullLooks = new int[1];
        final BatchSink sink = new FixtureSink() {
            @Override
            public List<ProviderBinding> providersFor(final int patternId) {
                return List.of(new ProviderBinding(patternId - 100, patternId, patternId % 2 == 1, false));
            }

            @Override
            public boolean providerBusy(final ProviderBinding binding) {
                fullLooks[0] += binding.providerId() == 0 ? 0 : 1;
                return false;
            }

            @Override
            public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
                return pat.patternId() == 100;
            }
        };
        final BatchExecutor executor = new BatchExecutor(catalog(patterns));
        final long start = System.nanoTime();
        final long pushed = executor.executeTick(job, OPS, sink, new WaitingBitMask());
        final long millis = (System.nanoTime() - start) / 1_000_000L;
        FixtureAssert.checkEquals(progressing, pushed, "the progressing task pushes every execution in the tick");
        FixtureAssert.check(job.tasks().get(0).isDone(), "the progressing task finishes");
        FixtureAssert.checkEquals(full, fullLooks[0], "each full task's provider is asked once in the tick");
        // Pass 1 visits all 51 tasks; passes 2..200,000 the progressing task alone; the last pass sees it done.
        FixtureAssert.checkEquals(full + 1L + (progressing - 1L) + 1L, executor.lastTickTaskVisits(),
                "full tasks are never visited after the first pass");
        System.out.println("  ops=" + OPS + ", 50 full + 1 progressing, 200,000 passes: " + millis + " ms, "
                + executor.lastTickTaskVisits() + " task visits");
    }

    /**
     * A fast-lane task waits for its input while a slow task pushes; the slow target returns that input
     * to the job within the tick (a synchronous output). The waiting task leaves the active list, then
     * comes back once the inventory moved and pushes what arrived in the same tick.
     */
    private static void testInputArrivingMidTickWakesWaitingTask() {
        final Map<Integer, FlatPattern> patterns = new HashMap<>();
        patterns.put(200, pattern(200, 0, DispatchLane.SLOW_AE2));
        patterns.put(201, pattern(201, 5, DispatchLane.FAST_BATCH));
        final BigInteger ten = BigInteger.TEN;
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 12, new UnifiedPlanBuilder(1, ten)
                .addExtracted(0, ten).addTask(200, ten).addTask(201, ten).build(ten, false), 0L);
        final int[] slowPushes = new int[1];
        final BatchSink sink = new FixtureSink() {
            @Override
            public List<ProviderBinding> providersFor(final int patternId) {
                return List.of(new ProviderBinding(patternId - 200, patternId, patternId == 201, false));
            }

            @Override
            public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
                if (++slowPushes[0] == 3) {
                    job.cpuInventory().addLong(5, 4L);
                }
                return true;
            }
        };
        final long pushed = new BatchExecutor(catalog(patterns)).executeTick(job, OPS, sink, new WaitingBitMask());
        FixtureAssert.checkEquals(14L, pushed, "10 slow pushes and the 4 executions whose input arrived");
        FixtureAssert.checkEquals(BigInteger.valueOf(6L), job.tasks().get(1).remainingExecutions(),
                "the waiting task pushed the input that arrived within the tick");
    }

    /**
     * 1,000 tasks wait, each for its own missing input, beside one fast-lane task that pushes one
     * execution a pass for 1,000 passes (every push takes from the job's inventory). Halfway, one waiting
     * task's input arrives. Later passes visit the pushing task and that one task only: a push supplies
     * nothing, so it wakes nobody, and a supply wakes only the tasks waiting on what it supplied.
     */
    private static void testOnlySuppliedWaitersComeBack() {
        final int waiting = 1_000;
        final long passes = 1_000L;
        final Map<Integer, FlatPattern> patterns = new HashMap<>();
        final UnifiedPlanBuilder builder = new UnifiedPlanBuilder(1, BigInteger.valueOf(passes));
        patterns.put(300, pattern(300, 0, DispatchLane.FAST_BATCH));
        builder.addTask(300, BigInteger.valueOf(passes));
        for (int i = 1; i <= waiting; i++) {
            patterns.put(300 + i, pattern(300 + i, 1_000 + i, DispatchLane.FAST_BATCH));
            builder.addTask(300 + i, BigInteger.TEN);
        }
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 13, builder.addExtracted(0, BigInteger.valueOf(passes))
                .build(BigInteger.valueOf(passes), false), 0L);
        final long[] pushes = new long[1];
        final BatchSink sink = new FixtureSink() {
            @Override
            public List<ProviderBinding> providersFor(final int patternId) {
                return List.of(new ProviderBinding(patternId - 300, patternId, true, false));
            }

            @Override
            public long queryFastCapacity(final ProviderBinding binding, final FlatPattern pat, final long maxBatch) {
                return pat.patternId() == 300 ? 1L : maxBatch;
            }

            @Override
            public boolean pushFastBatch(final ProviderBinding binding, final FlatPattern pat, final long batchCount) {
                if (pat.patternId() == 300 && ++pushes[0] == passes / 2) {
                    job.cpuInventory().addLong(1_007, 3L);
                }
                return true;
            }

            @Override
            public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
                return false;
            }
        };
        final BatchExecutor executor = new BatchExecutor(catalog(patterns));
        final long pushed = executor.executeTick(job, OPS, sink, new WaitingBitMask());
        FixtureAssert.checkEquals(passes + 3L, pushed, "1,000 pushes and the 3 executions whose input arrived");
        FixtureAssert.checkEquals(BigInteger.valueOf(7L), job.tasks().get(7).remainingExecutions(),
                "the supplied task pushed what arrived within the tick");
        // Pass 1: all 1,001 tasks; passes 2..1,000: the pushing task; the pass after the supply: the
        // supplied task, then once more (it pushed) before it waits again; the last pass sees the task done.
        FixtureAssert.checkEquals(waiting + 1L + (passes - 1L) + 2L + 1L, executor.lastTickTaskVisits(),
                "waiting tasks are not visited again unless what they wait on arrives");
        System.out.println("  1,000 waiting + 1 pushing, 1,000 passes: " + executor.lastTickTaskVisits()
                + " task visits (a revisit of every waiting task per pass would be over 1,000,000)");
    }

    private static FlatPattern pattern(final int id, final int inputKey, final DispatchLane lane) {
        return new FlatPattern(id, FlatSide.of(new int[] {inputKey}, new long[] {1L}),
                FlatSide.of(new int[] {1}, new long[] {1L}), lane);
    }

    private static PatternCatalog catalog(final Map<Integer, FlatPattern> patterns) {
        return new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return patterns.get(patternId);
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return Collections.emptyList();
            }
        };
    }

    /** A target that takes every fast batch, inputs always ready, energy unlimited. */
    private abstract static class FixtureSink implements BatchSink {
        @Override
        public long queryFastCapacity(final ProviderBinding binding, final FlatPattern pat, final long maxBatch) {
            return pat.patternId() >= 101 && pat.patternId() <= 150 ? 0L : maxBatch;
        }

        @Override
        public boolean pushFastBatch(final ProviderBinding binding, final FlatPattern pat, final long batchCount) {
            return true;
        }

        @Override
        public boolean slowInputsReady(final FlatPattern pat) {
            return true;
        }

        @Override
        public long boundByEnergy(final FlatPattern pat, final long maxBatch) {
            return maxBatch;
        }

        @Override
        public void consumeEnergy(final FlatPattern pat, final long executedCount) {
            // unlimited energy
        }
    }
}
