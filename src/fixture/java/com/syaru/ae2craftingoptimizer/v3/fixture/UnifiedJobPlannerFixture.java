package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.job.JobRegistry;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.BigIntegerPlanner;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Verifies {@code 10^1000} planning, shared intermediate demand aggregation, single-entity cancel,
 * and unified snapshot reporting without window double-counting.
 */
public final class UnifiedJobPlannerFixture {

    private UnifiedJobPlannerFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("UnifiedJobPlannerFixture: PASS");
    }

    public static void runAll() {
        // Recipe chain: 2 raw(0) -> 1 mid(1); 5 mid(1) -> 1 final(2)
        final FlatPattern pMid = new FlatPattern(
                1, FlatSide.of(new int[] {0}, new long[] {2L}), FlatSide.of(new int[] {1}, new long[] {1L}),
                DispatchLane.FAST_BATCH);
        final FlatPattern pFinal = new FlatPattern(
                2, FlatSide.of(new int[] {1}, new long[] {5L}), FlatSide.of(new int[] {2}, new long[] {1L}),
                DispatchLane.FAST_BATCH);

        final Map<Integer, FlatPattern> byId = new HashMap<>();
        byId.put(1, pMid);
        byId.put(2, pFinal);
        final Map<Integer, List<FlatPattern>> byOut = new HashMap<>();
        byOut.put(1, List.of(pMid));
        byOut.put(2, List.of(pFinal));

        final PatternCatalog catalog = new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return byId.get(patternId);
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return byOut.getOrDefault(keyId, Collections.emptyList());
            }
        };

        final BigInteger target = BigInteger.TEN.pow(1000);
        final BigInteger neededRaw = target.multiply(BigInteger.TEN); // 10^1001 <= 10^1024
        final BigCountTable stock = new BigCountTable();
        stock.addBig(0, neededRaw);

        final BigIntegerPlanner planner = new BigIntegerPlanner(catalog);
        final UnifiedPlan plan = planner.plan(stock, 2, target);
        FixtureAssert.check(plan.isComplete(), "10^1000 plan must complete");
        FixtureAssert.checkEquals(neededRaw, plan.extractedFromNetwork().getBig(0), "exact raw extract");
        FixtureAssert.checkEquals(2, plan.tasks().size(), "2 aggregated tasks");

        // Submit both a normal 10-item job and a 10^1000 job into one registry
        final JobRegistry registry = new JobRegistry();
        final WaitingBitMask mask = new WaitingBitMask();
        final UnifiedPlan smallPlan = planner.plan(stock, 2, BigInteger.TEN);
        final UnifiedJob bigJob = new UnifiedJob(UUID.randomUUID(), 1, plan, 100L);
        final UnifiedJob smallJob = new UnifiedJob(UUID.randomUUID(), 1, smallPlan, 105L);
        registry.register(bigJob);
        registry.register(smallJob);

        FixtureAssert.checkEquals(2, registry.snapshotCpu(1, 120L).size(), "no normal job dropped");

        // Expect output on bigJob, then cancel atomically and confirm wait mask + stock fully released
        bigJob.expectOutput(2, target, mask);
        FixtureAssert.check(mask.isWaited(2), "wait mask set");

        final BigCountTable returned = new BigCountTable();
        FixtureAssert.check(
                registry.cancel(bigJob.meta().jobId(), mask, (id, amount) -> {
                    returned.addBig(id, amount);
                    return amount;
                }),
                "cancel succeeds");
        FixtureAssert.check(!mask.isWaited(2), "wait mask cleared atomically on cancel");
        FixtureAssert.checkEquals(neededRaw, returned.getBig(0), "all 10^1001 raw items returned");
        FixtureAssert.checkEquals(1, registry.snapshotCpu(1, 130L).size(), "normal job remains intact");
        FixtureAssert.checkEquals(List.of(smallJob), registry.activeJobs(), "cancel updates routing");

        checkInsertSemantics(planner, stock, catalog);
        checkLongRouting(catalog, smallPlan);
        checkFirstConsumesAll(catalog, plan);
        checkReentrantRouting(catalog, smallPlan);

        // Verify >10^1024 request fails fast
        FixtureAssert.checkThrows(
                ArithmeticException.class,
                () -> planner.plan(stock, 2, AmountMath.MAX_AMOUNT.add(BigInteger.ONE)),
                "plan > 10^1024 rejected");
    }

    /**
     * AE2's {@code CraftingCpuLogic.insert}: intermediates are held, the final output counts but flows
     * on to storage, SIMULATE changes nothing, and finishing releases every remaining wait.
     */
    private static void checkInsertSemantics(
            final BigIntegerPlanner planner, final BigCountTable stock, final PatternCatalog catalog) {
        final WaitingBitMask mask = new WaitingBitMask();
        final GridRuntime<Integer> runtime = new GridRuntime<>(catalog);
        final UnifiedJob job = runtime.submitDirect(3, planner.plan(stock, 2, BigInteger.TEN), 0L);
        for (int key = 0; key <= 2; key++) {
            runtime.keyIndex().idOf(key);
        }
        job.expectOutput(1, BigInteger.valueOf(50L), runtime.waitingMask());
        job.expectOutput(2, BigInteger.TEN, runtime.waitingMask());
        job.expectOutput(0, BigInteger.ONE, runtime.waitingMask());
        final BigInteger simulated = runtime.routeInsertIntoJobs(1, BigInteger.valueOf(80L), true);
        FixtureAssert.checkEquals(BigInteger.valueOf(50L), simulated, "simulate takes what is awaited");
        FixtureAssert.checkEquals(BigInteger.valueOf(50L), job.waitingFor().getBig(1), "simulate changes nothing");
        FixtureAssert.checkEquals(BigInteger.valueOf(50L),
                runtime.routeInsertIntoJobs(1, BigInteger.valueOf(80L), false), "intermediate held");
        FixtureAssert.checkEquals(BigInteger.ZERO,
                runtime.routeInsertIntoJobs(2, BigInteger.TEN, false), "final output flows on to storage");
        FixtureAssert.checkEquals(BigInteger.ZERO, job.meta().remainingTarget(), "final output counted");
        FixtureAssert.check(job.isFinished(), "job finishes once the whole target arrived");
        FixtureAssert.check(runtime.waitingMask().isWaited(0), "byproduct still awaited before cleanup");
        final BigCountTable returned = new BigCountTable();
        runtime.tickJob(job.meta().jobId(), 1L, null, (id, amount) -> {
            returned.addBig(id, amount);
            return amount;
        });
        FixtureAssert.check(!runtime.waitingMask().isWaited(0), "finish releases every remaining wait");
        FixtureAssert.checkEquals(0, runtime.jobs().size(), "finished job removed");
        FixtureAssert.check(runtime.jobs().activeJobs().isEmpty(), "completion updates routing");
        FixtureAssert.check(!mask.isWaited(0), "unrelated mask untouched");
    }

    private static void checkLongRouting(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = new GridRuntime<>(catalog);
        runtime.keyIndex().idOf(0);
        runtime.keyIndex().idOf(1);
        final UnifiedJob old = runtime.submitDirect(1, plan, 0L);
        final UnifiedJob second = runtime.submitDirect(2, plan, 0L);
        final List<UnifiedJob> previous = runtime.jobs().activeJobs();
        final UnifiedJob first = runtime.submitDirect(old.meta().jobId(), 1, plan, 1L);
        final List<UnifiedJob> active = runtime.jobs().activeJobs();
        FixtureAssert.checkEquals(List.of(old, second), previous, "prior callers keep their snapshot");
        FixtureAssert.checkEquals(List.of(first, second), active, "replacement keeps insertion order");
        FixtureAssert.checkThrows(UnsupportedOperationException.class, active::clear, "snapshot stays immutable");
        first.expectOutputLong(1, 3L, runtime.waitingMask());
        second.expectOutputLong(1, 4L, runtime.waitingMask());
        FixtureAssert.checkEquals(7L, runtime.routeInsertLong(1, Long.MAX_VALUE, true), "simulate all waits");
        FixtureAssert.checkEquals(2L, runtime.routeInsertLong(1, 2L, false), "first consumes the whole offer");
        FixtureAssert.checkEquals(BigInteger.ONE, first.waitingFor().getBig(1), "first in registration order");
        FixtureAssert.checkEquals(4L, second.waitingFor().getLongClamped(1), "second untouched");
        FixtureAssert.checkEquals(5L, runtime.routeInsertLong(1, 6L, false), "spills to second job");
        FixtureAssert.check(!runtime.waitingMask().isWaited(1), "all waits satisfied");
        FixtureAssert.check(active == runtime.jobs().activeJobs(), "repeated routing reuses one snapshot");
    }

    private static void checkFirstConsumesAll(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = new GridRuntime<>(catalog);
        for (int key = 0; key <= 2; key++) {
            runtime.keyIndex().idOf(key);
        }
        final UnifiedJob first = runtime.submitDirect(1, plan, 0L);
        final UnifiedJob second = runtime.submitDirect(2, plan, 0L);
        final BigInteger huge = BigInteger.TEN.pow(68);
        first.expectOutput(2, huge.add(BigInteger.ONE), runtime.waitingMask());
        second.expectOutputLong(2, 1L, runtime.waitingMask());
        first.deliverTargetTo((key, amount, simulate) -> amount);
        second.deliverTargetTo((key, amount, simulate) -> {
            throw new AssertionError("second requester called after full acceptance");
        });
        FixtureAssert.checkEquals(huge, runtime.routeInsertIntoJobs(2, huge, true), "simulate beyond long");
        FixtureAssert.checkEquals(huge, runtime.routeInsertIntoJobs(2, huge, false), "deliver beyond long");
        FixtureAssert.checkEquals(BigInteger.ONE, first.waitingFor().getBig(2), "first took the whole offer");
        FixtureAssert.checkEquals(BigInteger.ONE, second.waitingFor().getBig(2), "second wait untouched");
        second.deliverTargetTo((key, amount, simulate) -> amount);
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(2, 1L, true), "simulate single");
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(2, 1L, false), "deliver single");
        FixtureAssert.check(first.waitingFor().isZero(2), "AE2's order: the next delivery starts at the first job");
        FixtureAssert.checkEquals(BigInteger.ONE, second.waitingFor().getBig(2), "second still waits");
        FixtureAssert.check(runtime.waitingMask().isWaited(2), "second wait still registered");
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(2, 3L, false), "the first is done: the second takes one");
        FixtureAssert.check(second.waitingFor().isZero(2), "second wait cleared");
        FixtureAssert.check(!runtime.waitingMask().isWaited(2), "every final wait cleared");
    }

    private static void checkReentrantRouting(final PatternCatalog catalog, final UnifiedPlan plan) {
        final GridRuntime<Integer> runtime = new GridRuntime<>(catalog);
        for (int key = 0; key <= 2; key++) {
            runtime.keyIndex().idOf(key);
        }
        final UnifiedJob first = runtime.submitDirect(1, plan, 0L);
        final UnifiedJob second = runtime.submitDirect(2, plan, 0L);
        first.expectOutputLong(2, 1L, runtime.waitingMask());
        second.expectOutputLong(2, 1L, runtime.waitingMask());
        first.deliverTargetTo((key, amount, simulate) -> {
            runtime.jobs().remove(first.meta().jobId());
            final UnifiedJob third = runtime.submitDirect(3, plan, 1L);
            third.expectOutputLong(2, 1L, runtime.waitingMask());
            third.deliverTargetTo((id, count, mode) -> count);
            FixtureAssert.checkEquals(2L, runtime.routeInsertLong(key, 3L, true), "nested insert sees new jobs");
            return amount;
        });
        second.deliverTargetTo((key, amount, simulate) -> amount);
        FixtureAssert.checkEquals(2L, runtime.routeInsertLong(2, 3L, false), "outer insert sees original jobs");
        FixtureAssert.check(second.waitingFor().isZero(2), "removal did not skip second");
        FixtureAssert.checkEquals(1L, runtime.routeInsertLong(2, 3L, false), "next insert sees third");
        FixtureAssert.check(!runtime.waitingMask().isWaited(2), "all final waits cleared");
    }
}
