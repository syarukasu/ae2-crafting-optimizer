package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.core.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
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
 * A provider that a partial push leaves busy (a remainder in its send list) is skipped at once for the
 * rest of the tick, as a whole: it is not asked a second time, not for this pattern and not for another,
 * while the next provider still takes the rest. A push that took everything asked never asks whether the
 * provider is busy; a partial push that left it free asks it again as before. Two providers that take
 * everything share the step as AE2's sweeps of one copy per provider share it: half each, one call each.
 */
public final class DispatchBusyFixture {
    private static final int FIRST = 50;
    private static final int SECOND = 51;

    private DispatchBusyFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("DispatchBusyFixture: PASS");
    }

    public static void runAll() {
        busyAfterPartialIsSkippedAtOnce();
        fullPushNeverAsksBusy();
        partialPushOnAFreeProviderAsksAgain();
    }

    /** A scripted sink: provider 0 takes {@code firstTakes} per call and is busy after a partial push. */
    private static final class Sink implements BatchSink {
        final int[] pushes = new int[2];
        final int[] busyAsks = new int[2];
        final boolean[] busy = new boolean[2];
        final long firstTakes;
        final boolean busyAfterPartial;

        Sink(final long firstTakes, final boolean busyAfterPartial) {
            this.firstTakes = firstTakes;
            this.busyAfterPartial = busyAfterPartial;
        }

        @Override
        public List<ProviderBinding> providersFor(final int patternId) {
            return List.of(new ProviderBinding(0, 70, false, false), new ProviderBinding(1, 71, false, false));
        }

        @Override
        public boolean providerBusy(final ProviderBinding binding) {
            busyAsks[binding.providerId()]++;
            return busy[binding.providerId()];
        }

        @Override
        public long pushSlowBatch(final ProviderBinding binding, final FlatPattern pattern, final long max) {
            final int provider = binding.providerId();
            pushes[provider]++;
            if (busy[provider]) {
                return 0L;
            }
            final long took = provider == 0 ? Math.min(max, firstTakes) : max;
            busy[provider] = provider == 0 && took < max && busyAfterPartial;
            return took;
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
            return pushSlowBatch(binding, pat, 1L) == 1L;
        }

        @Override
        public long boundByEnergy(final FlatPattern pat, final long maxBatch) {
            return maxBatch;
        }

        @Override
        public boolean consumeEnergy(final FlatPattern pat, final long executedCount) {
            return true;
        }
    }

    private static FlatPattern pattern(final int id, final int input, final int output) {
        return new FlatPattern(id, FlatSide.of(new int[] {input}, new long[] {1L}),
                FlatSide.of(new int[] {output}, new long[] {1L}), DispatchLane.SLOW_AE2);
    }

    private static long run(final Sink sink, final boolean twoPatterns) {
        final FlatPattern first = pattern(FIRST, 0, 1);
        final FlatPattern second = pattern(SECOND, 2, 3);
        final PatternCatalog catalog = new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return patternId == FIRST ? first : patternId == SECOND ? second : null;
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return Collections.emptyList();
            }
        };
        final BigInteger execs = BigInteger.TEN;
        final UnifiedPlanBuilder builder = new UnifiedPlanBuilder(9, execs).addExtracted(0, execs).addTask(FIRST, execs);
        if (twoPatterns) {
            builder.addExtracted(2, execs).addTask(SECOND, execs);
        }
        final UnifiedPlan plan = builder.build(execs, false);
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 3, plan, 0L);
        return new BatchExecutor(catalog).executeTick(job, 1_000L, sink, new WaitingBitMask());
    }

    private static void busyAfterPartialIsSkippedAtOnce() {
        final Sink sink = new Sink(3L, true);
        final long pushed = run(sink, true);
        FixtureAssert.checkEquals(20L, pushed, "the other provider takes the rest of both patterns");
        FixtureAssert.checkEquals(1, sink.pushes[0], "the busy provider is pushed once in the tick, for no pattern again");
        FixtureAssert.checkEquals(2, sink.busyAsks[0], "asked once before its push and once after the partial push");
    }

    private static void fullPushNeverAsksBusy() {
        final Sink sink = new Sink(Long.MAX_VALUE, true);
        final long pushed = run(sink, false);
        FixtureAssert.checkEquals(10L, pushed, "the two providers take the whole step");
        FixtureAssert.checkEquals(1, sink.pushes[0], "one call for the first provider's 5");
        FixtureAssert.checkEquals(1, sink.pushes[1], "one call for the second provider's 5, as AE2's sweeps alternate");
        FixtureAssert.checkEquals(1, sink.busyAsks[0], "a push that took all it was asked is not followed by a busy ask");
    }

    private static void partialPushOnAFreeProviderAsksAgain() {
        final Sink sink = new Sink(3L, false);
        final long pushed = run(sink, false);
        FixtureAssert.checkEquals(10L, pushed, "a free provider that takes 3 per call takes its share of the step");
        FixtureAssert.checkEquals(2, sink.pushes[0], "3 + 2 of its 5: asked again while it takes");
        FixtureAssert.checkEquals(1, sink.pushes[1], "the second provider takes its 5 in one call");
    }
}
