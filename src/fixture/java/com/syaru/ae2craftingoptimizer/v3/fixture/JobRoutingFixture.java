package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.exec.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatSide;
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
        oneDeliveryOneCredit(catalog, plan);
        sharedInputAcrossElevenOrders(catalog, plan);
        turnsRotate(catalog, plan);
        keysKeepTheirOwnTurn(catalog, plan);
        simulationMovesNothing(catalog, plan);
        beyondLongMixes(catalog, plan);
        leaversAreSkipped(catalog, plan);
        shrinkingRegistryWraps(catalog, plan);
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

    /** Eleven orders from the snapshot. Replay 2,800 shared units as 35 equal returns with no target limits. */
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
            final long expected = demand[i] == 0L ? 0L : 560L;
            FixtureAssert.checkEquals(expected, group[i].cpuInventory().getLongClamped(3), "share " + i);
            FixtureAssert.checkEquals(demand[i] - expected, group[i].waitingFor().getLongClamped(3), "balance " + i);
        }
    }

    /** A final without a requester goes on to storage. It cannot complete a second order on its way. */
    private static void oneDeliveryOneCredit(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] group = jobs(runtime, plan, 3);
        for (final UnifiedJob job : group) {
            job.expectOutputLong(FINAL, 4L, runtime.waitingMask());
        }
        group[1].deliverTargetTo((key, amount, simulate) -> amount.min(BigInteger.ONE));
        FixtureAssert.checkEquals(0L, runtime.routeInsertLong(FINAL, 2L, true), "storage receives both in simulation");
        FixtureAssert.checkEquals(0L, runtime.routeInsertLong(FINAL, 2L, false), "storage receives both");
        FixtureAssert.checkEquals(BigInteger.TWO, group[0].meta().completedTarget(), "one order credited");
        FixtureAssert.checkEquals(BigInteger.ZERO, group[1].meta().completedTarget(), "no duplicate credit");
        FixtureAssert.checkEquals(BigInteger.ONE, runtime.routeInsertIntoJobs(FINAL, BigInteger.valueOf(5), true),
                "partial requester simulation");
        FixtureAssert.checkEquals(BigInteger.ONE, runtime.routeInsertIntoJobs(FINAL, BigInteger.valueOf(5), false),
                "requester took one, four flow to the network");
        FixtureAssert.checkEquals(BigInteger.valueOf(4), group[1].meta().completedTarget(), "four for the second order");
        FixtureAssert.checkEquals(BigInteger.ONE, group[2].meta().completedTarget(), "only the fifth is new");
        FixtureAssert.checkEquals(BigInteger.TWO, group[0].meta().completedTarget(), "no second pass");
    }

    private static void turnsRotate(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 3);
        jobs[0].expectOutput(3, HUGE, runtime.waitingMask());
        jobs[1].expectOutputLong(3, 5L, runtime.waitingMask());
        jobs[2].expectOutputLong(3, 5L, runtime.waitingMask());
        FixtureAssert.checkEquals(3L, runtime.routeInsertLong(3, 3L, false), "first insertion");
        FixtureAssert.checkEquals(HUGE.subtract(BigInteger.valueOf(3L)), jobs[0].waitingFor().getBig(3),
                "first job took the whole first insertion");
        FixtureAssert.checkEquals(3L, runtime.routeInsertLong(3, 3L, false), "second insertion");
        FixtureAssert.checkEquals(2L, jobs[1].waitingFor().getLongClamped(3), "turn passed to the second job");
        FixtureAssert.checkEquals(HUGE.subtract(BigInteger.valueOf(3L)), jobs[0].waitingFor().getBig(3),
                "first job waits for its turn");
        FixtureAssert.checkEquals(7L, runtime.routeInsertLong(3, 7L, false), "third insertion wraps");
        FixtureAssert.check(jobs[2].waitingFor().isZero(3), "third job took all it awaits");
        FixtureAssert.checkEquals(HUGE.subtract(BigInteger.valueOf(5L)), jobs[0].waitingFor().getBig(3),
                "the rest flowed on to the first job in the same call");
        FixtureAssert.checkEquals(10L, runtime.routeInsertLong(3, 10L, false), "fourth insertion");
        FixtureAssert.check(jobs[1].waitingFor().isZero(3), "turn after the first job: the second");
        FixtureAssert.checkEquals(HUGE.subtract(BigInteger.valueOf(13L)), jobs[0].waitingFor().getBig(3),
                "a job done with the key is passed over, nothing is withheld");
        FixtureAssert.checkEquals(BigInteger.valueOf(23L), jobs[0].cpuInventory().getBig(3)
                .add(jobs[1].cpuInventory().getBig(3)).add(jobs[2].cpuInventory().getBig(3)),
                "every unit inserted is held by exactly one job");
    }

    private static void keysKeepTheirOwnTurn(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 2);
        jobs[0].expectOutputLong(3, 4L, runtime.waitingMask());
        jobs[1].expectOutputLong(3, 4L, runtime.waitingMask());
        jobs[0].expectOutputLong(4, 4L, runtime.waitingMask());
        jobs[1].expectOutputLong(4, 4L, runtime.waitingMask());
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(3, 1L, false), "key 3 moves its turn");
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(4, 1L, false), "key 4 starts at its own turn");
        FixtureAssert.checkEquals(3L, jobs[0].waitingFor().getLongClamped(4), "key 4 went to the first job");
        FixtureAssert.checkEquals(4L, jobs[1].waitingFor().getLongClamped(4), "unrelated key untouched");
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(3, 1L, false), "key 3 continues");
        FixtureAssert.checkEquals(3L, jobs[1].waitingFor().getLongClamped(3), "key 3 at the second job");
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
        FixtureAssert.checkEquals(2L, jobs[0].waitingFor().getLongClamped(3), "turn still at the first job");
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

    private static void shrinkingRegistryWraps(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = runtime(catalog);
        final UnifiedJob[] jobs = jobs(runtime, plan, 3);
        for (final UnifiedJob job : jobs) {
            job.expectOutputLong(3, 2L, runtime.waitingMask());
        }
        FixtureAssert.checkEquals(4L, runtime.routeInsertLong(3, 4L, false), "turn moves to the third job");
        runtime.jobs().remove(jobs[2].meta().jobId());
        runtime.jobs().remove(jobs[1].meta().jobId());
        FixtureAssert.checkEquals(0L, runtime.routeInsertLong(3, 1L, false), "only a satisfied job remains");
        final UnifiedJob late = runtime.submitDirect(9, plan, 1L);
        late.expectOutputLong(3, 1L, runtime.waitingMask());
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(3, 5L, false), "a turn past the end wraps");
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
