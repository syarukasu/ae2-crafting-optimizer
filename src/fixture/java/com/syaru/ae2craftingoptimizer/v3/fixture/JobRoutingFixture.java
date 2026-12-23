package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.BigIntegerPlanner;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.Collections;
import java.util.List;

/**
 * Per-key turns of {@code insertIntoCpus} over the grid's jobs: once a job actually took part of a key,
 * the next insertion of that key starts at the job after it; what is left flows on, wrapping, in the
 * same call; a simulation moves no turn; another key keeps its own turn; jobs that left the registry
 * during a call are skipped; amounts beyond a long mix with long ones.
 */
public final class JobRoutingFixture {
    private static final int RAW = 0;
    private static final int MID = 1;
    private static final int FINAL = 2;
    private static final BigInteger HUGE = BigInteger.TEN.pow(68);

    private JobRoutingFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("JobRoutingFixture: PASS");
    }

    public static void runAll() {
        final PatternCatalog catalog = catalog();
        final BigCountTable stock = new BigCountTable();
        stock.addBig(RAW, BigInteger.TEN.pow(6));
        final UnifiedPlan plan = new BigIntegerPlanner(catalog).plan(stock, FINAL, BigInteger.TEN);
        finalFlowsOnAsInAe2(catalog, plan);
        sharedInputAcrossElevenOrders(catalog, plan);
        firstJobFirst(catalog, plan);
        everyKeyFromTheFirstJob(catalog, plan);
        simulationMovesNothing(catalog, plan);
        beyondLongMixes(catalog, plan);
        leaversAreSkipped(catalog, plan);
        laterJobsComeAfter(catalog, plan);
    }

    private static GridRuntime<Integer> runtime(final PatternCatalog catalog) {
        final GridRuntime<Integer> runtime = new GridRuntime<>(catalog);
        for (int key = 0; key <= 4; key++) {
            runtime.keyIndex().idOf(key);
        }
        return runtime;
    }

    private static UnifiedJob[] jobs(final GridRuntime<Integer> runtime, final UnifiedPlan plan, final int count) {
        final UnifiedJob[] jobs = new UnifiedJob[count];
        for (int i = 0; i < count; i++) {
            jobs[i] = runtime.submitDirect(i + 1, plan, 0L);
        }
        return jobs;
    }

    /** Eleven orders from the snapshot, 2,800 shared units as 35 returns: AE2's first CPU takes what it awaits. */
    private static void sharedInputAcrossElevenOrders(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] group = jobs(runtime, plan, 11);
        final long[] demand = {32308527L, 0L, 0L, 0L, 321600L, 0L, 0L, 12229592L, 68106036L, 0L, 19110272L};
        for (int i = 0; i < group.length; i++) {
            if (demand[i] > 0) {
                group[i].expectOutputLong(3, demand[i], runtime.waitingMask());
            }
        }
        for (int delivery = 0; delivery < 35; delivery++) {
            FixtureAssert.checkEquals(80L, runtime.routeInsertLong(3, 80L, true), "simulated capacity");
            FixtureAssert.checkEquals(80L, runtime.routeInsertLong(3, 80L, false), "whole return");
        }
        for (int i = 0; i < group.length; i++) {
            final long expected = i == 0 ? 2800L : 0L;
            FixtureAssert.checkEquals(expected, group[i].cpuInventory().getLongClamped(3), "share " + i);
            FixtureAssert.checkEquals(demand[i] - expected, group[i].waitingFor().getLongClamped(3), "balance " + i);
        }
    }

    /**
     * AE2's {@code CraftingCpuLogic.insert} on an awaited final output: the job counts the whole amount as delivered
     * and returns what its requester took; the rest is offered to the next job, then goes on to storage.
     */
    private static void finalFlowsOnAsInAe2(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] group = jobs(runtime, plan, 3);
        for (final UnifiedJob job : group) {
            job.expectOutputLong(FINAL, 4L, runtime.waitingMask());
        }
        group[1].deliverTargetTo((key, amount, simulate) -> amount.min(BigInteger.ONE));
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(FINAL, 2L, true), "the second requester's one, simulated");
        FixtureAssert.checkEquals(BigInteger.ZERO, group[0].meta().completedTarget(), "a simulation credits nothing");
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(FINAL, 2L, false), "the second requester took one");
        FixtureAssert.checkEquals(BigInteger.TWO, group[0].meta().completedTarget(), "the first job counts both");
        FixtureAssert.checkEquals(BigInteger.TWO, group[1].meta().completedTarget(), "the two it did not keep go on");
        FixtureAssert.checkEquals(BigInteger.ONE, group[2].meta().completedTarget(), "the one its requester left");
        FixtureAssert.checkEquals(BigInteger.ONE, runtime.routeInsertIntoJobs(FINAL, BigInteger.valueOf(5), false),
                "five more: the second requester takes one again");
        FixtureAssert.checkEquals(BigInteger.valueOf(4), group[0].meta().completedTarget(), "first job: its last two");
        FixtureAssert.checkEquals(BigInteger.valueOf(4), group[1].meta().completedTarget(), "second job: its last two");
        FixtureAssert.checkEquals(BigInteger.valueOf(4), group[2].meta().completedTarget(), "third job: its last three");
    }

    /** Every insertion starts at the first job; the next job gets only what the first does not await. */
    private static void firstJobFirst(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 3);
        jobs[0].expectOutputLong(3, 5L, runtime.waitingMask());
        jobs[1].expectOutput(3, HUGE, runtime.waitingMask());
        jobs[2].expectOutputLong(3, 5L, runtime.waitingMask());
        FixtureAssert.checkEquals(3L, runtime.routeInsertLong(3, 3L, false), "first insertion");
        FixtureAssert.checkEquals(2L, jobs[0].waitingFor().getLongClamped(3), "the first job took it");
        FixtureAssert.checkEquals(3L, runtime.routeInsertLong(3, 3L, false), "second insertion, from the first job again");
        FixtureAssert.check(jobs[0].waitingFor().isZero(3), "the first job took the two it still awaited");
        FixtureAssert.checkEquals(HUGE.subtract(BigInteger.ONE), jobs[1].waitingFor().getBig(3), "the rest: the second");
        FixtureAssert.checkEquals(7L, runtime.routeInsertLong(3, 7L, false), "third insertion");
        FixtureAssert.checkEquals(HUGE.subtract(BigInteger.valueOf(8L)), jobs[1].waitingFor().getBig(3),
                "the second job awaits more than comes: the third gets nothing, as AE2's third CPU");
        FixtureAssert.checkEquals(5L, jobs[2].waitingFor().getLongClamped(3), "third job untouched");
        FixtureAssert.checkEquals(BigInteger.valueOf(13L), jobs[0].cpuInventory().getBig(3)
                .add(jobs[1].cpuInventory().getBig(3)).add(jobs[2].cpuInventory().getBig(3)),
                "every unit inserted is held by exactly one job");
    }

    /** Each key starts at the first job too: no key keeps a turn of its own. */
    private static void everyKeyFromTheFirstJob(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 2);
        for (final UnifiedJob job : jobs) {
            job.expectOutputLong(3, 4L, runtime.waitingMask());
            job.expectOutputLong(4, 4L, runtime.waitingMask());
        }
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(3, 1L, false), "key 3");
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(4, 1L, false), "key 4");
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(3, 1L, false), "key 3 again");
        FixtureAssert.checkEquals(2L, jobs[0].waitingFor().getLongClamped(3), "key 3 twice to the first job");
        FixtureAssert.checkEquals(3L, jobs[0].waitingFor().getLongClamped(4), "key 4 to the first job");
        FixtureAssert.checkEquals(4L, jobs[1].waitingFor().getLongClamped(3), "second job untouched");
        FixtureAssert.checkEquals(4L, jobs[1].waitingFor().getLongClamped(4), "second job untouched");
    }

    private static void simulationMovesNothing(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 2);
        jobs[0].expectOutputLong(3, 4L, runtime.waitingMask());
        jobs[1].expectOutputLong(3, 4L, runtime.waitingMask());
        for (int i = 0; i < 3; i++) {
            FixtureAssert.checkEquals(8L, runtime.routeInsertLong(3, 9L, true), "simulate everything");
            FixtureAssert.checkEquals(BigInteger.valueOf(2L),
                    runtime.routeInsertIntoJobs(3, BigInteger.TWO, true), "simulate a part");
        }
        FixtureAssert.checkEquals(4L, jobs[0].waitingFor().getLongClamped(3), "simulation took nothing");
        FixtureAssert.checkEquals(2L, runtime.routeInsertLong(3, 2L, false), "first real insertion");
        FixtureAssert.checkEquals(2L, jobs[0].waitingFor().getLongClamped(3), "the first job first");
        FixtureAssert.checkEquals(4L, jobs[1].waitingFor().getLongClamped(3), "second job untouched");
    }

    private static void beyondLongMixes(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 3);
        jobs[0].expectOutputLong(3, 1L, runtime.waitingMask());
        jobs[1].expectOutput(3, HUGE, runtime.waitingMask());
        jobs[2].expectOutputLong(3, Long.MAX_VALUE, runtime.waitingMask());
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(3, 1L, false), "long insertion");
        final BigInteger offer = HUGE.add(BigInteger.valueOf(Long.MAX_VALUE)).add(BigInteger.TEN);
        final BigInteger taken = runtime.routeInsertIntoJobs(3, offer, false);
        FixtureAssert.checkEquals(HUGE.add(BigInteger.valueOf(Long.MAX_VALUE)), taken,
                "one call fills every waiting job, the rest goes on to storage");
        FixtureAssert.checkEquals(HUGE, jobs[1].cpuInventory().getBig(3), "the beyond-long job got its whole wait");
        FixtureAssert.checkEquals(BigInteger.valueOf(Long.MAX_VALUE), jobs[2].cpuInventory().getBig(3),
                "the long job got its whole wait");
        FixtureAssert.check(!runtime.waitingMask().isWaited(3), "no wait left");
    }

    private static void leaversAreSkipped(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 3);
        jobs[0].expectOutputLong(FINAL, 1L, runtime.waitingMask());
        jobs[1].expectOutputLong(FINAL, 5L, runtime.waitingMask());
        jobs[2].expectOutputLong(FINAL, 5L, runtime.waitingMask());
        jobs[0].deliverTargetTo((key, amount, simulate) -> {
            if (!simulate) {
                runtime.jobs().remove(jobs[1].meta().jobId());
            }
            return amount;
        });
        jobs[1].deliverTargetTo((key, amount, simulate) -> {
            throw new AssertionError("a job that left the grid was offered the key");
        });
        jobs[2].deliverTargetTo((key, amount, simulate) -> amount);
        FixtureAssert.checkEquals(3L, runtime.routeInsertLong(FINAL, 3L, false), "first and third job");
        FixtureAssert.checkEquals(5L, jobs[1].waitingFor().getLongClamped(FINAL), "the moved job kept its wait");
        FixtureAssert.checkEquals(3L, jobs[2].waitingFor().getLongClamped(FINAL), "the third job took the rest");
    }

    /** A job registered later comes after the earlier ones, as a CPU added to AE2's grid. */
    private static void laterJobsComeAfter(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 2);
        for (final UnifiedJob job : jobs) {
            job.expectOutputLong(3, 2L, runtime.waitingMask());
        }
        final UnifiedJob late = runtime.submitDirect(9, plan, 1L);
        late.expectOutputLong(3, 2L, runtime.waitingMask());
        FixtureAssert.checkEquals(3L, runtime.routeInsertLong(3, 3L, false), "three units");
        FixtureAssert.check(jobs[0].waitingFor().isZero(3), "the first job filled");
        FixtureAssert.checkEquals(1L, jobs[1].waitingFor().getLongClamped(3), "the second job took the one left");
        FixtureAssert.checkEquals(2L, late.waitingFor().getLongClamped(3), "the later job waits its place");
        runtime.jobs().remove(jobs[0].meta().jobId());
        runtime.jobs().remove(jobs[1].meta().jobId());
        FixtureAssert.checkEquals(2L, runtime.routeInsertLong(3, 5L, false), "the earlier jobs gone: the later one");
        FixtureAssert.check(late.waitingFor().isZero(3), "the job registered later got its share");
    }

    private static PatternCatalog catalog() {
        final FlatPattern mid = new FlatPattern(1, FlatSide.of(new int[] {RAW}, new long[] {2L}),
                FlatSide.of(new int[] {MID}, new long[] {1L}), DispatchLane.FAST_BATCH);
        final FlatPattern last = new FlatPattern(2, FlatSide.of(new int[] {MID}, new long[] {5L}),
                FlatSide.of(new int[] {FINAL}, new long[] {1L}), DispatchLane.FAST_BATCH);
        return new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return patternId == 1 ? mid : patternId == 2 ? last : null;
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return keyId == MID ? List.of(mid) : keyId == FINAL ? List.of(last) : Collections.emptyList();
            }
        };
    }
}
