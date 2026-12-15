package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import com.syaru.ae2craftingoptimizer.v3.exec.AssemblyTurns;
import com.syaru.ae2craftingoptimizer.v3.exec.PassFold;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Competing 1k components and tablets use the same matrix. The processing task keeps its position. */
public final class RecipeTurnFixture implements BatchSink, PatternCatalog {
    private static final BigInteger HUGE = BigInteger.TEN.pow(100);
    private final List<Integer> order = new ArrayList<>();
    private final long[] counts = new long[3];
    private final AssemblyTurns turns;
    private final UnifiedJob job;
    private final BatchExecutor executor = new BatchExecutor(this);
    private final WaitingBitMask mask = new WaitingBitMask();
    private long space;
    private boolean denyFirst;

    private RecipeTurnFixture() {
        var plan = new UnifiedPlanBuilder(10, HUGE).addExtracted(0, HUGE)
                .addTask(0, HUGE).addTask(1, HUGE).addTask(2, HUGE).build(BigInteger.ONE, false);
        job = new UnifiedJob(UUID.randomUUID(), 1, plan, 0L);
        turns = new AssemblyTurns(job.tasks(), id -> id != 1);
    }

    public static void main(String[] args) {
        RecipeTurnFixture test = new RecipeTurnFixture();
        for (int i = 0; i < 1200; i++) {
            test.tick(480L);
            check(test.order.equals(i % 2 == 0 ? List.of(0, 1, 2) : List.of(2, 1, 0)), "stable processing order");
        }
        check(test.counts[0] == 288000 && test.counts[2] == 288000, "both recipes got a turn");
        test.denyFirst = true;
        test.tick(1000000000L);
        check(test.counts[2] == 1000288000L, "no artificial split when the other recipe refused");
        test.denyFirst = false;
        test.tick(0);
        test.tick(7);
        check(test.counts[0] == 288007L, "a full machine does not advance the first task");
        BigInteger accepted = BigInteger.valueOf(test.counts[0] + test.counts[2]);
        check(test.job.cpuInventory().getBig(0).equals(HUGE.subtract(accepted)), "exact stock");
        for (int i : new int[]{0, 2}) {
            check(test.job.waitingFor().getBig(10 + i).equals(BigInteger.valueOf(test.counts[i])), "exact wait");
            check(test.job.tasks().get(i).patternId() == i, "no persisted task reorder");
        }
        System.out.println("Recipe turn fixture passed (same matrix, internal rotation, one billion in one tick)");
    }

    private void tick(long capacity) {
        order.clear();
        space = capacity;
        long pushed = executor.executeTick(job, Integer.MAX_VALUE, this, mask);
        check(space == 0L && pushed == capacity && turns.accepted() == capacity, "all capacity immediately used");
    }

    @Override
    public List<ProviderBinding> providersFor(int patternId) {
        order.add(patternId);
        return patternId == 1 ? List.of() : List.of(new ProviderBinding(patternId, 1, true, false));
    }

    @Override
    public FlatPattern patternById(int id) {
        return new FlatPattern(id, FlatSide.of(new int[]{0}, new long[]{1}),
                FlatSide.of(new int[]{10 + id}, new long[]{1}), DispatchLane.FAST_BATCH);
    }

    @Override
    public List<FlatPattern> patternsProducing(int id) {
        return List.of();
    }

    @Override
    public PassFold passFold() {
        return PassFold.NONE.withTurns(turns);
    }

    @Override
    public long queryFastCapacity(ProviderBinding binding, FlatPattern pattern, long maxBatch) {
        return pattern.patternId() == 0 && denyFirst ? 0 : Math.min(space, maxBatch);
    }

    @Override
    public boolean pushFastBatch(ProviderBinding binding, FlatPattern pattern, long copies) {
        counts[pattern.patternId()] += copies;
        space -= copies;
        return true;
    }

    @Override
    public boolean slowInputsReady(FlatPattern pattern) {
        throw new AssertionError("unexpected slow task");
    }

    @Override
    public boolean pushSlowSingle(ProviderBinding binding, FlatPattern pattern) {
        throw new AssertionError("unexpected slow push");
    }

    @Override
    public long boundByEnergy(FlatPattern pattern, long max) {
        return max;
    }

    @Override
    public boolean consumeEnergy(FlatPattern pattern, long count) {
        return true;
    }
}
