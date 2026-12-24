package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.unified.front.GridCatalog;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import java.util.List;

/** The first consumer of a shared return must leave a turn for the input that regenerates it. */
public final class SharedInputFixture {
    private static final AEKey WATER = key("recycled");
    private static final AEKey FIRST = key("ordinary");
    private static final AEKey SECOND = key("reagent");
    private static final AEKey PRODUCT = key("product");
    private static final IGrid GRID = grid();

    private SharedInputFixture() {
    }

    public static void main(String[] args) {
        sameRoundAsAe2();
        lateReturnAlsoShares();
        heldInputsAreUsedThisTick();
        noRoundingAtLongBoundary();
        System.out.println("Shared return fixture passed (AE2 first turn, recycled stock, same-tick reuse, overflow)");
    }

    private static void sameRoundAsAe2() {
        CpuWorld ae2 = new CpuWorld();
        ae2.inventory.insert(WATER, 144000, Actionable.MODULATE);
        ae2.task(nativePattern(ae2, 4000, FIRST), 55, ae2.provider(1L));
        ae2.task(nativePattern(ae2, 100, SECOND), 40, ae2.provider(2L));
        ae2.tick(Integer.MAX_VALUE);
        Trial t = trial(144000, 55, 40, false);
        check(t.tick(1) == 75, "35 plus 40, not all 36 to the first consumer");
        check(waiting(t, FIRST) == ae2.waitingFor.extract(FIRST, 100, Actionable.SIMULATE), "first as in R01");
        check(waiting(t, SECOND) == ae2.waitingFor.extract(SECOND, 100, Actionable.SIMULATE), "second as in R01");
        t.supply(SECOND, 40);
        check(t.tick(2) == 40 && waiting(t, WATER) == 80000, "the second consumer feeds the producer");
        t.supply(WATER, 80000);
        check(t.tick(3) == 20, "recycled stock is used on arrival");
        check(t.job.cpuInventory().nonZeroCount() == 0, "no stock lost or stranded");
        for (var task : t.job.tasks()) {
            check(task.isDone(), "all planned executions went through");
        }
    }

    /** The third provider supplies water after both consumers have already waited in the first pass. */
    private static void lateReturnAlsoShares() {
        Trial t = trial(0L, 55, 40, false);
        check(t.tick(1) == 76, "one source push, then 35 + 40 after the mid-tick arrival");
        check(waiting(t, FIRST) == 35L && waiting(t, SECOND) == 40L, "an arrival opens both consumers");
    }

    private static void heldInputsAreUsedThisTick() {
        Trial rejected = trial(144000, 55, 40, true);
        check(rejected.tick(1) == 36 && waiting(rejected, FIRST) == 36, "use unclaimed share in the same tick");
        check(waiting(rejected, SECOND) == 0L, "no phantom receipts on refusal");
        Trial shortTask = trial(144000, 55, 1, false);
        check(shortTask.tick(1) == 36 && waiting(shortTask, SECOND) == 1, "short second task");
        shortTask.job.cpuInventory().addLong(id(WATER), 144000L);
        check(shortTask.sink.firstBatch(0, 36) == 36, "completed consumer no longer competes");
        Trial small = trial(4000, 55, 40, false);
        check(small.tick(1) == 1 && waiting(small, FIRST) == 1, "the first full copy takes its AE2 turn");
    }

    private static void noRoundingAtLongBoundary() {
        Trial t = trial(144000, 55, 40, false);
        BigInteger huge = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);
        t.job.cpuInventory().setExact(id(WATER), huge);
        long expected = huge.add(BigInteger.valueOf(100)).divide(BigInteger.valueOf(4100)).longValueExact();
        check(t.sink.firstBatch(0, Long.MAX_VALUE) == expected, "exact beyond long");
        check(t.job.cpuInventory().getBig(id(WATER)).equals(huge), "a share is not a debit");
        t.job.cpuInventory().setExact(id(WATER), BigInteger.TEN.pow(1024));
        check(t.sink.firstBatch(0, Integer.MAX_VALUE) == Integer.MAX_VALUE, "no cap on a huge job");
    }

    private static Trial trial(long held, long firstCount, long secondCount, boolean secondFull) {
        IPatternDetails first = recipe("first", WATER, 4000, new GenericStack(FIRST, 1));
        IPatternDetails second = recipe("second", WATER, 100, new GenericStack(SECOND, 1));
        IPatternDetails source = recipe("source", SECOND, 1, new GenericStack(PRODUCT, 1), new GenericStack(WATER, 2000));
        var plan = new UnifiedPlanBuilder(id(PRODUCT), BigInteger.valueOf(40));
        if (held == 0L) {
            plan.addExtracted(id(SECOND), BigInteger.ONE);
        } else {
            plan.addExtracted(id(WATER), BigInteger.valueOf(held));
        }
        plan.addTask(PatternIds.id(first), BigInteger.valueOf(firstCount));
        plan.addTask(PatternIds.id(second), BigInteger.valueOf(secondCount));
        plan.addTask(PatternIds.id(source), BigInteger.valueOf(40));
        var runtime = GridCatalog.runtime(null);
        var job = runtime.submitDirect(1, plan.build(BigInteger.ONE, false), 0);
        var open = new BulkWorld.Port().add(new BulkWorld.Target(false)
                .room(WATER, BulkWorld.INFINITE).room(SECOND, BulkWorld.INFINITE));
        var full = new BulkWorld.Port().add(new BulkWorld.Target(false));
        var sink = SlowLaneProbe.sink(job, GRID, (g, details) -> {
            if (held == 0L && details == source) {
                job.cpuInventory().addLong(id(WATER), 144000L);
            }
            return List.of(secondFull && details == second ? full : open);
        }, runtime.waitingMask());
        return new Trial(runtime, job, sink);
    }

    private record Trial(GridRuntime<AEKey> runtime, UnifiedJob job, JobSink sink) {
        long tick(long tick) {
            SlowLaneProbe.begin(sink, GRID, runtime.waitingMask(), tick);
            return runtime.executor().executeTick(job, Integer.MAX_VALUE, sink, runtime.waitingMask());
        }

        void supply(AEKey key, long count) {
            check(runtime.routeInsertLong(key, count, false) == count, "full exact receipt");
        }
    }

    private static AEKey key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, 0, 0);
    }

    private static long waiting(Trial t, AEKey key) {
        return t.job.waitingFor().getLongClamped(id(key));
    }

    private static int id(AEKey key) {
        return KeyIndex.GLOBAL.idOf(key);
    }

    private static CpuWorld.Pattern nativePattern(CpuWorld cpu, long amount, AEKey product) {
        return cpu.pattern(new GenericStack[] {new GenericStack(product, 1)},
                new CpuWorld.Input(new GenericStack(WATER, amount), 1, null));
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
}
