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
import java.util.List;
import java.util.UUID;

/**
 * 3.0.1, 7.2b: a fast push goes in AE2's order. It is sized to what the job's inventory and the network's
 * energy cover then, its inputs leave the inventory before the target is called and come back when it
 * refuses, and its energy is drawn once the target took it. Less than the step booked is reported
 * ({@link BatchSink#bookingDrift}); the fast lane stays, and a push the energy does not cover waits for a
 * later tick, as AE2's does.
 */
public final class BookingDriftFixture {
    private static final int PATTERN = 30;
    private static final long EXECUTIONS = 10L;
    private static final FlatPattern FAST = new FlatPattern(PATTERN, FlatSide.of(new int[] {0}, new long[] {1L}),
            FlatSide.of(new int[] {1}, new long[] {1L}), DispatchLane.FAST_BATCH);

    private BookingDriftFixture() {
    }

    public static void runAll() {
        energyShortWaitsForTheNextTick();
        stockMovedSizesThePush();
        shortDrawKeepsTheLane();
        stockTakenDuringAPushLeavesItsInputs();
        stockGoneAtTheProbeTakesNothing();
        refusedPushPutsItsInputsBack();
        System.out.println("  booking drift: inputs out before the push, sized to stock and energy, the lane stays");
    }

    /** The network pays the step's batch, then nothing by the time the push goes: it waits a tick. */
    private static void energyShortWaitsForTheNextTick() {
        final UnifiedJob job = job();
        final Sink sink = new Sink(job);
        sink.when.energyLeft = 0L;
        tick(job, sink, EXECUTIONS);
        FixtureAssert.checkEquals(0L, sink.seen.fast + sink.seen.slow, "nothing goes without its energy");
        FixtureAssert.checkEquals(0, sink.seen.fastQueries, "the target is not asked for a push that cannot go");
        FixtureAssert.checkEquals(EXECUTIONS, job.cpuInventory().getLongClamped(0), "no input left the inventory");
        FixtureAssert.checkEquals(1, sink.seen.drifts, "the short energy is reported");
        FixtureAssert.check(sink.seen.reason.contains("energy"), "the report names the energy: " + sink.seen.reason);
        sink.when.energyLeft = Long.MAX_VALUE;
        tick(job, sink, EXECUTIONS);
        FixtureAssert.checkEquals(EXECUTIONS, sink.seen.fast, "the next tick pushes it all on the fast lane");
        FixtureAssert.checkEquals(0L, sink.seen.slow, "the fast lane stays");
        FixtureAssert.checkEquals(0L, job.cpuInventory().getLongClamped(0), "its inputs left the inventory");
    }

    /** The job's stock moves after the step booked it: the push takes what is there, on the fast lane. */
    private static void stockMovedSizesThePush() {
        final UnifiedJob job = job();
        final Sink sink = new Sink(job);
        sink.moves.atStep = 6L;
        tick(job, sink, EXECUTIONS);
        FixtureAssert.checkEquals(4L, sink.seen.fast, "the push takes the four copies the stock covers");
        FixtureAssert.checkEquals(0L, sink.seen.slow, "the fast lane stays");
        FixtureAssert.checkEquals(0L, job.cpuInventory().getLongClamped(0), "their inputs left the inventory");
        FixtureAssert.checkEquals(2, sink.seen.drifts, "each push that found the stock short reports it");
        FixtureAssert.check(sink.seen.reason.contains("stock"), "the report names the stock: " + sink.seen.reason);
    }

    /** The network pays less than a fast push drew: the push stays booked, and so does the lane. */
    private static void shortDrawKeepsTheLane() {
        final UnifiedJob job = job();
        final Sink sink = new Sink(job);
        sink.when.perPush = 3L;
        sink.when.shortDraw = true;
        tick(job, sink, EXECUTIONS);
        FixtureAssert.checkEquals(EXECUTIONS, sink.seen.fast, "every push takes the fast lane");
        FixtureAssert.checkEquals(0L, sink.seen.slow, "the fast lane stays");
        FixtureAssert.checkEquals(1, sink.seen.drifts, "the short draw is reported once");
        FixtureAssert.check(sink.seen.reason.contains("energy"), "the report names the energy: " + sink.seen.reason);
    }

    /** Stock leaves while the target takes a batch whose inputs were out before, as AE2's: nothing is short. */
    private static void stockTakenDuringAPushLeavesItsInputs() {
        final UnifiedJob job = job();
        final Sink sink = new Sink(job);
        sink.when.perPush = 3L;
        sink.moves.onPush = 8L;
        tick(job, sink, EXECUTIONS);
        FixtureAssert.checkEquals(3L, sink.seen.fast, "the batch in flight is whole");
        FixtureAssert.checkEquals(0, sink.seen.shortages, "nothing it took was short");
        FixtureAssert.checkEquals(0L, sink.seen.slow, "the fast lane stays");
        FixtureAssert.checkEquals(0L, job.cpuInventory().getLongClamped(0), "the rest went with the stock");
        FixtureAssert.check(sink.seen.reason.contains("stock"), "the next push reports the stock: " + sink.seen.reason);
    }

    /** Stock leaves while the target is probed: the take finds it short, takes nothing and the push does not go. */
    private static void stockGoneAtTheProbeTakesNothing() {
        final UnifiedJob job = job();
        final Sink sink = new Sink(job);
        sink.moves.onProbe = 6L;
        tick(job, sink, EXECUTIONS);
        FixtureAssert.checkEquals(0L, sink.seen.fast + sink.seen.slow, "no push goes");
        FixtureAssert.checkEquals(1, sink.seen.shortages, "the short input is counted");
        FixtureAssert.checkEquals(4L, job.cpuInventory().getLongClamped(0), "all or none: nothing left the inventory");
        FixtureAssert.check(sink.seen.reason.contains("inventory"), "the report names the inventory: " + sink.seen.reason);
    }

    /** The target refuses: the inputs taken out for it come back, as AE2 reinjects them. */
    private static void refusedPushPutsItsInputsBack() {
        final UnifiedJob job = job();
        final Sink sink = new Sink(job);
        sink.when.refuse = true;
        tick(job, sink, EXECUTIONS);
        FixtureAssert.checkEquals(0L, sink.seen.fast + sink.seen.slow, "no push goes");
        FixtureAssert.checkEquals(EXECUTIONS, job.cpuInventory().getLongClamped(0), "every input came back");
        FixtureAssert.checkEquals(0, sink.seen.drifts, "a refusal is no drift");
    }

    private static UnifiedJob job() {
        final BigInteger executions = BigInteger.valueOf(EXECUTIONS);
        return new UnifiedJob(UUID.randomUUID(), 3, new UnifiedPlanBuilder(1, executions).addExtracted(0, executions)
                .addTask(PATTERN, executions).build(executions, false), 0L);
    }

    private static void tick(final UnifiedJob job, final Sink sink, final long ops) {
        sink.when.stepLooked = false;
        new BatchExecutor(new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return patternId == PATTERN ? FAST : null;
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return Collections.emptyList();
            }
        }).executeTick(job, ops, sink, new WaitingBitMask());
    }

    /** What a test sets: the target's batch per push and whether it refuses, and the network's energy. */
    private static final class Conditions {
        private long perPush = Long.MAX_VALUE;
        private long energyLeft = Long.MAX_VALUE;
        private boolean shortDraw;
        private boolean refuse;
        private boolean stepLooked;
    }

    /** Stock leaving the job's inventory under the executor: after the step's look, at the probe, in the push. */
    private static final class Moves {
        private long atStep;
        private long onProbe;
        private long onPush;
    }

    /** What the executor did through the sink. */
    private static final class Seen {
        private int fastQueries;
        private int drifts;
        private int shortages;
        private long fast;
        private long slow;
        private String reason = "";
    }

    /**
     * One fast-capable provider; the slow lane takes every copy. The step's look at the energy, the tick's
     * first, sees it all; later looks see {@link Conditions#energyLeft}.
     */
    private static final class Sink implements BatchSink {
        private final UnifiedJob job;
        private final ProviderBinding binding = new ProviderBinding(0, 1, true, false);
        private final Conditions when = new Conditions();
        private final Moves moves = new Moves();
        private final Seen seen = new Seen();

        Sink(final UnifiedJob job) {
            this.job = job;
        }

        @Override
        public List<ProviderBinding> providersFor(final int patternId) {
            return List.of(this.binding);
        }

        @Override
        public long queryFastCapacity(final ProviderBinding target, final FlatPattern pattern, final long maxBatch) {
            this.seen.fastQueries++;
            this.job.cpuInventory().subtractUpToLong(0, this.moves.onProbe);
            this.moves.onProbe = 0L;
            return Math.min(maxBatch, this.when.perPush);
        }

        @Override
        public boolean pushFastBatch(final ProviderBinding target, final FlatPattern pattern, final long batchCount) {
            if (this.when.refuse) {
                return false;
            }
            this.job.cpuInventory().subtractUpToLong(0, this.moves.onPush);
            this.moves.onPush = 0L;
            this.seen.fast += batchCount;
            return true;
        }

        @Override
        public boolean slowInputsReady(final FlatPattern pattern) {
            return true;
        }

        @Override
        public boolean pushSlowSingle(final ProviderBinding target, final FlatPattern pattern) {
            this.seen.slow++;
            return true;
        }

        @Override
        public long boundByEnergy(final FlatPattern pattern, final long maxBatch) {
            if (this.when.stepLooked) {
                return Math.min(maxBatch, this.when.energyLeft);
            }
            this.when.stepLooked = true;
            this.job.cpuInventory().subtractUpToLong(0, this.moves.atStep);
            return maxBatch;
        }

        @Override
        public boolean consumeEnergy(final FlatPattern pattern, final long executedCount) {
            final boolean paid = !this.when.shortDraw;
            this.when.shortDraw = false;
            return paid;
        }

        @Override
        public void inventoryShort() {
            this.seen.shortages++;
        }

        @Override
        public void bookingDrift(final String why) {
            this.seen.drifts++;
            this.seen.reason = this.seen.reason + why + "; ";
        }
    }
}
