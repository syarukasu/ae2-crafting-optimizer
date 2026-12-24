package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PassProbe;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.unified.front.GridCatalog;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.PassFold;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.List;
import java.util.Random;

/**
 * 3.0.1 item 4: a job's pass plan ({@code PassPlanner}, {@link PassFold}) is made once and changes nothing a
 * pass pushes.
 * <ul>
 *   <li>Groups: the earlier consumer of a byproduct is alternating (its first turn is shared); the last
 *       consumer, the producer and a task that touches no byproduct are independent.</li>
 *   <li>Vanilla equivalence: every task's first batch equals ACO 3.0.1's share computation, for random and
 *       beyond-long stock, and an independent task's first batch is what its inputs allow.</li>
 *   <li>Executor equivalence: ticks with the fold push and await exactly what ticks that ask every task for its
 *       first batch push and await (ACO 3.0.1's executor), arrivals included.</li>
 *   <li>Turns: made when the CPU starts competing, kept while it competes (rotation state), dropped after; the
 *       fold is not rebuilt while nothing changes.</li>
 * </ul>
 */
public final class PassFoldFixture {
    private static final AEKey WATER = key("fold_water");
    private static final AEKey FIRST = key("fold_first");
    private static final AEKey SECOND = key("fold_second");
    private static final AEKey PRODUCT = key("fold_product");
    private static final AEKey ORE = key("fold_ore");
    private static final AEKey INGOT = key("fold_ingot");
    private static final IGrid GRID = grid();

    private PassFoldFixture() {
    }

    public static void main(String[] args) {
        groups();
        sameFirstBatches();
        sameTicks();
        turns();
        System.out.println("Pass fold fixture passed (groups, 20000 first batches equal to 3.0.1 incl. beyond a long,"
                + " ticks equal to asking every task, turns kept while competing)");
    }

    private static void groups() {
        Trial t = trial();
        PassFold fold = t.sink.passFold();
        check(fold.alternating(0), "the earlier byproduct consumer shares its first turn");
        check(!fold.alternating(1) && !fold.alternating(2) && !fold.alternating(3),
                "the last consumer, the producer and the plain task are independent");
        check(!fold.alternating(64) && fold.turns() == null, "beyond the tasks nothing folds; no turns alone");
    }

    private static void sameFirstBatches() {
        Random random = new Random(20261215L);
        for (int round = 0; round < 500; round++) {
            Trial t = trial();
            for (int draw = 0; draw < 10; draw++) {
                BigInteger stock = draw == 0 && round % 5 == 0 ? BigInteger.TEN.pow(30 + round % 7)
                        : BigInteger.valueOf(random.nextInt(300_000));
                t.job.cpuInventory().setExact(id(WATER), stock);
                for (int task = 0; task < 4; task++) {
                    long available = draw == 9 ? Long.MAX_VALUE : 1L + random.nextInt(100);
                    long folded = t.sink.passFold().alternating(task) ? t.sink.firstBatch(task, available) : available;
                    check(folded == PassProbe.reference(t.job, task, available),
                            "task " + task + " stock " + stock + " available " + available);
                }
            }
        }
    }

    private static void sameTicks() {
        Trial folded = trial();
        Trial asked = trial();
        BatchSink unfolded = PassProbe.unfolded(asked.sink, asked.job.tasks().size());
        for (long tick = 1; tick <= 4; tick++) {
            long a = folded.tick(tick, folded.sink);
            long b = asked.tick(tick, unfolded);
            check(a == b, "tick " + tick + ": " + a + " pushed with the fold, " + b + " asking every task");
            for (AEKey key : List.of(WATER, FIRST, SECOND, PRODUCT, INGOT)) {
                check(waiting(folded, key) == waiting(asked, key), "the same awaited " + key + " at tick " + tick);
            }
            folded.supply(SECOND, waiting(folded, SECOND));
            asked.supply(SECOND, waiting(asked, SECOND));
            folded.supply(WATER, waiting(folded, WATER));
            asked.supply(WATER, waiting(asked, WATER));
        }
    }

    private static void turns() {
        Trial t = trial();
        PassFold plain = t.sink.passFold();
        PassProbe.prepare(t.sink, false);
        check(t.sink.passFold() == plain, "not competing: the fold stays as made");
        PassProbe.prepare(t.sink, true);
        PassFold competing = t.sink.passFold();
        check(competing.turns() != null && competing.alternating(0) && !competing.alternating(3),
                "competing: assembler turns join the same groups");
        PassProbe.prepare(t.sink, true);
        check(t.sink.passFold() == competing, "still competing: the same turns, their rotation kept");
        PassProbe.prepare(t.sink, false);
        check(t.sink.passFold().turns() == null && t.sink.passFold().alternating(0), "turns dropped, groups kept");
    }

    /** Two consumers of recycled water, its producer, and a plain smelt: water held for 36 first turns. */
    private static Trial trial() {
        IPatternDetails first = recipe("fold_first", WATER, 4000, new GenericStack(FIRST, 1));
        IPatternDetails second = recipe("fold_second", WATER, 100, new GenericStack(SECOND, 1));
        IPatternDetails source = recipe("fold_source", SECOND, 1, new GenericStack(PRODUCT, 1),
                new GenericStack(WATER, 2000));
        IPatternDetails smelt = recipe("fold_smelt", ORE, 1, new GenericStack(INGOT, 1));
        var plan = new UnifiedPlanBuilder(id(PRODUCT), BigInteger.valueOf(40));
        plan.addExtracted(id(WATER), BigInteger.valueOf(144_000)).addExtracted(id(ORE), BigInteger.valueOf(64));
        plan.addTask(PatternIds.id(first), BigInteger.valueOf(55));
        plan.addTask(PatternIds.id(second), BigInteger.valueOf(40));
        plan.addTask(PatternIds.id(source), BigInteger.valueOf(40));
        plan.addTask(PatternIds.id(smelt), BigInteger.valueOf(64));
        GridRuntime<AEKey> runtime = GridCatalog.runtime(null);
        UnifiedJob job = runtime.submitDirect(1, plan.build(BigInteger.ONE, false), 0);
        var open = new BulkWorld.Port().add(new BulkWorld.Target(false).room(WATER, BulkWorld.INFINITE)
                .room(SECOND, BulkWorld.INFINITE).room(ORE, BulkWorld.INFINITE));
        JobSink sink = SlowLaneProbe.sink(job, GRID, (g, details) -> List.of(open), runtime.waitingMask());
        return new Trial(runtime, job, sink);
    }

    private record Trial(GridRuntime<AEKey> runtime, UnifiedJob job, JobSink sink) {
        long tick(long tick, BatchSink through) {
            SlowLaneProbe.begin(sink, GRID, runtime.waitingMask(), tick);
            return runtime.executor().executeTick(job, Integer.MAX_VALUE, through, runtime.waitingMask());
        }

        void supply(AEKey key, long count) {
            if (count > 0L) {
                check(runtime.routeInsertLong(key, count, false) == count, "full exact receipt");
            }
        }
    }

    private static long waiting(Trial t, AEKey key) {
        return t.job.waitingFor().getLongClamped(id(key));
    }

    private static AEKey key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, 0, 0);
    }

    private static int id(AEKey key) {
        return KeyIndex.GLOBAL.idOf(key);
    }

    private static IPatternDetails recipe(String name, AEKey key, long amount, GenericStack... outputs) {
        var input = new BigWorld.Input(new GenericStack[] {new GenericStack(key, amount)}, 1, null, false);
        return new BigWorld.Pattern(name, outputs, new BigWorld.Input[] {input});
    }

    private static IGrid grid() {
        IEnergyService energy = BigWorld.proxy(IEnergyService.class, (m, a) -> a[0]);
        return BigWorld.proxy(IGrid.class, (m, a) -> switch (m.getName()) {
            case "getEnergyService" -> energy;
            case "getCraftingService", "getStorageService" -> null;
            default -> throw new AssertionError(m.getName());
        });
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
