package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.unified.front.DriverProbe;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumJobDriver;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * One server tick of a large job as a quantum computer runs it, on the unified engine: 3,620,000 pending
 * executions of a processing pattern over six providers (full, blocking, crafting lock, a target that
 * takes 1,000 copies and a part, another mod's provider taking 64 a tick, two free targets), a pattern
 * with substitutes, fuzzy variants and a tool at 10^21 executions, and 1,000 tasks waiting for inputs,
 * at 528,384 and at {@code Integer.MAX_VALUE} operations. Reported: input resolutions and extractions,
 * target resolutions and target calls, provider calls, and the tick's milliseconds; checked: every input
 * is in the CPU, a target or a send list, blocking and lock modes keep AE2's push, nothing taken back
 * looks like a supply, the 10^21 task stays exact, and a tick marks its CPU dirty once.
 */
public final class HighLoadBenchFixture {
    private static final long PENDING = 3_620_000L;
    private static final long QUANTUM_OPS = 528_384L;
    private static final int WAITING = 1_000;
    private static final BigInteger HUGE = BigInteger.TEN.pow(21);

    private HighLoadBenchFixture() {
    }

    public static void main(String[] args) {
        check(AcoFlags.ENABLE_DIAG, "the bench runs with -Daco.diag=true");
        for (int warm = 0; warm < 3; warm++) {
            World world = new World();
            world.tick(QUANTUM_OPS, 1L + warm);
        }
        World quantum = new World();
        Report first = quantum.tick(QUANTUM_OPS, 100L);
        Report second = quantum.tick(QUANTUM_OPS, 101L);
        quantum.verify(first.pushed + second.pushed);
        World unbounded = new World();
        Report max = unbounded.tick(Integer.MAX_VALUE, 200L);
        unbounded.verify(max.pushed);
        dirtyOncePerTick();
        System.out.println("  ops 528,384, tick 1: " + first);
        System.out.println("  ops 528,384, tick 2: " + second);
        System.out.println("  ops Integer.MAX_VALUE: " + max);
        check(first.millis < 250 && second.millis < 250 && max.millis < 250, "every tick takes a few milliseconds");
        System.out.println("High load bench fixture passed (3.62M pending, 10^21 substitutes task, 1,000 waiting "
                + "tasks; conservation, blocking/lock kept, no rollback wake, 10^21 exact, one dirty mark a tick)");
    }

    /** What one tick did. */
    record Report(long pushed, long millis, long resolves, long takes, long bulkPushes, long patternPushes,
            long targetResolutions, long targetCalls, long visits) {
        @Override
        public String toString() {
            return pushed + " executions in " + millis + " ms; input resolutions " + resolves + ", extractions "
                    + takes + "; bulk pushes " + bulkPushes + ", pushPattern calls " + patternPushes
                    + "; target resolutions " + targetResolutions + ", target calls " + targetCalls
                    + "; task visits " + visits;
        }
    }

    /** The job, its providers and its grid. */
    private static final class World {
        final AEKey a = key("a", BigWorld.ITEMS, null);
        final AEKey b = key("b", BigWorld.ITEMS, null);
        final AEKey fluid = key("water", BigWorld.FLUIDS, null);
        final AEKey out = key("alloy", BigWorld.ITEMS, null);
        final Object metal = new Object();
        final AEKey plate = key("plate", BigWorld.ITEMS, metal);
        final AEKey plateVariant = key("plate_worn", BigWorld.ITEMS, metal);
        final AEKey sub1 = key("sub1", BigWorld.ITEMS, null);
        final AEKey sub2 = key("sub2", BigWorld.ITEMS, null);
        final AEKey hammer = key("hammer", BigWorld.ITEMS, null);
        final AEKey gear = key("gear", BigWorld.ITEMS, null);
        final BulkWorld.Port full = new BulkWorld.Port().add(new BulkWorld.Target(false));
        final BulkWorld.Port blocking = port(true, false, BulkWorld.INFINITE);
        final BulkWorld.Port lock = port(false, true, BulkWorld.INFINITE);
        final BulkWorld.Port partial = new BulkWorld.Port().add(new BulkWorld.Target(false)
                .room(a, 2_001).room(b, 1_001).room(fluid, 250_100));
        final Foreign foreign = new Foreign();
        final BulkWorld.Port free = new BulkWorld.Port().add(infinite()).add(infinite());
        final BulkWorld.Port gears = new BulkWorld.Port().add(new BulkWorld.Target(true)
                .room(plate.getType(), BulkWorld.INFINITE));
        final IPatternDetails alloy;
        final IPatternDetails gearing;
        final UnifiedJob job;
        final JobSink sink;
        final WaitingBitMask mask = new WaitingBitMask();
        final BatchExecutor executor;
        final Map<AEKey, BigInteger> initial = new java.util.HashMap<>();
        public final IGrid grid = grid();

        public World() {
            alloy = new BigWorld.Pattern("alloy", new GenericStack[] {new GenericStack(out, 1)}, new BigWorld.Input[] {
                input(a, 2, null, false), input(b, 1, null, false), input(fluid, 250, null, false)});
            gearing = new BigWorld.Pattern("gear", new GenericStack[] {new GenericStack(gear, 1)}, new BigWorld.Input[] {
                new BigWorld.Input(new GenericStack[] {new GenericStack(plate, 1)}, 2, hammer, true),
                new BigWorld.Input(new GenericStack[] {new GenericStack(sub1, 1), new GenericStack(sub2, 1)}, 1, null,
                        false)});
            UnifiedPlanBuilder plan = new UnifiedPlanBuilder(id(out), BigInteger.valueOf(PENDING))
                    .addTask(PatternIds.id(alloy), BigInteger.valueOf(PENDING)).addTask(PatternIds.id(gearing), HUGE);
            List<IPatternDetails> waiting = new ArrayList<>();
            for (int i = 0; i < WAITING; i++) {
                AEKey missing = key("missing" + i, BigWorld.ITEMS, null);
                IPatternDetails details = new BigWorld.Pattern("w" + i, new GenericStack[] {new GenericStack(out, 1)},
                        new BigWorld.Input[] {input(missing, 1, null, false)});
                waiting.add(details);
                plan.addTask(PatternIds.id(details), BigInteger.ONE);
            }
            stock(plan, a, BigInteger.valueOf(PENDING * 2));
            stock(plan, b, BigInteger.valueOf(PENDING));
            stock(plan, fluid, BigInteger.valueOf(PENDING * 250));
            stock(plan, plateVariant, BigInteger.TEN.pow(15));
            stock(plan, sub2, BigInteger.TEN.pow(15));
            job = new UnifiedJob(UUID.randomUUID(), 1, plan.build(BigInteger.ONE, false), 0L);
            List<ICraftingProvider> alloyProviders = List.of(full, blocking, lock, partial, foreign, free);
            sink = SlowLaneProbe.sink(job, grid, (g, details) -> details == alloy ? alloyProviders
                    : details == gearing ? List.of(gears) : List.of(free), mask);
            executor = new BatchExecutor(new PatternCatalog() {
                @Override
                public FlatPattern patternById(int patternId) {
                    return PatternIds.flat(patternId);
                }

                @Override
                public List<FlatPattern> patternsProducing(int keyId) {
                    return Collections.emptyList();
                }
            });
        }

        private void stock(UnifiedPlanBuilder plan, AEKey key, BigInteger amount) {
            plan.addExtracted(id(key), amount);
            initial.put(key, amount);
        }

        Report tick(long ops, long serverTick) {
            SlowLaneProbe.begin(sink, grid, mask, serverTick);
            long[] before = diag();
            int resolutionsBefore = resolutions();
            long callsBefore = targetCalls();
            long start = System.nanoTime();
            long pushed = executor.executeTick(job, ops, sink, mask);
            long millis = (System.nanoTime() - start) / 1_000_000L;
            long[] after = diag();
            check(job.cpuInventory().drainRaised(key -> { }) == 0, "nothing taken back looked like a supply");
            return new Report(pushed, millis, after[0] - before[0], after[1] - before[1], after[2] - before[2],
                    after[3] - before[3], resolutions() - resolutionsBefore, targetCalls() - callsBefore,
                    executor.lastTickTaskVisits());
        }

        private static long[] diag() {
            return new long[] {Diag.get(Diag.Counter.SLOW_RESOLVES), Diag.get(Diag.Counter.SLOW_TAKES),
                Diag.get(Diag.Counter.BULK_PUSHES), Diag.get(Diag.Counter.PATTERN_PUSHES)};
        }

        private List<BulkWorld.Port> ports() {
            return List.of(full, blocking, lock, partial, free, gears);
        }

        private int resolutions() {
            int sum = 0;
            for (BulkWorld.Port port : ports()) {
                sum += port.resolutions;
            }
            return sum;
        }

        private long targetCalls() {
            long sum = foreign.calls;
            for (BulkWorld.Port port : ports()) {
                sum += port.inserts();
            }
            return sum;
        }

        /** Conservation, AE2's modes kept, the 10^21 task exact. */
        void verify(long pushed) {
            for (AEKey key : List.of(a, b, fluid, plateVariant, sub2)) {
                BigInteger held = job.cpuInventory().getBig(id(key));
                long out = foreign.received.getLong(key);
                for (BulkWorld.Port port : ports()) {
                    out += port.held(key);
                }
                check(held.add(BigInteger.valueOf(out)).equals(initial.get(key)), key + ": every unit is in the CPU, a "
                        + "target or a send list (" + held + " + " + out + " of " + initial.get(key) + ")");
            }
            check(blocking.targets.get(0).held.getLong(a) == 2 && lock.targets.get(0).held.getLong(a) == 2,
                    "blocking mode and the crafting lock let AE2's push take one copy each");
            check(partial.sendList.getLong(a) == 1 && partial.sendList.getLong(fluid) == 150,
                    "the partial target took 1,000 copies and a part, its remainder queued: " + partial.sendList);
            check(full.inserts() <= 3 * 2, "the full provider was probed, not pushed: " + full.inserts());
            BigInteger left = job.tasks().get(1).remainingExecutions();
            long gears = gearsPushed();
            check(left.equals(HUGE.subtract(BigInteger.valueOf(gears))), "the 10^21 task stays exact: " + left);
            check(job.waitingFor().getBig(id(hammer)).equals(BigInteger.valueOf(gears * 2)),
                    "the hammer of every gear is awaited back");
            check(pushed >= gears, "the gears are part of the tick's executions");
        }

        private long gearsPushed() {
            return gears.targets.get(0).held.getLong(plateVariant) / 2;
        }

        private static BulkWorld.Target infinite() {
            return new BulkWorld.Target(true).room(BigWorld.ITEMS, BulkWorld.INFINITE)
                    .room(BigWorld.FLUIDS, BulkWorld.INFINITE);
        }

        private static BulkWorld.Port port(boolean blocking, boolean lock, long room) {
            BulkWorld.Port port = new BulkWorld.Port().add(new BulkWorld.Target(true).room(BigWorld.ITEMS, room)
                    .room(BigWorld.FLUIDS, room));
            port.blocking = blocking;
            port.lockAfterPush = lock;
            return port;
        }
    }

    /** Another mod's provider (not AE2's pattern provider): AE2's push only, 64 copies a tick. */
    private static final class Foreign implements ICraftingProvider {
        final Object2LongOpenHashMap<AEKey> received = new Object2LongOpenHashMap<>();
        long calls;
        int taken;

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of();
        }

        @Override
        public boolean isBusy() {
            return false;
        }

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            calls++;
            if (taken >= 64) {
                return false;
            }
            taken++;
            for (KeyCounter slot : inputs) {
                for (Object2LongMap.Entry<AEKey> row : slot) {
                    received.addTo(row.getKey(), row.getLongValue());
                }
            }
            return true;
        }
    }

    /** A tick's driver notes changes; the CPU is marked dirty once, by its tick's end. */
    private static void dirtyOncePerTick() {
        int[] marks = new int[1];
        Object host = BigWorld.proxy(com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost.class, (m, a) -> {
            if ("aco$markDirty".equals(m.getName())) {
                marks[0]++;
                return null;
            }
            throw new AssertionError(m.getName());
        });
        QuantumJobDriver driver = DriverProbe.tickDriver(host);
        for (int job = 0; job < 64; job++) {
            driver.markClusterDirty();
        }
        check(marks[0] == 0 && DriverProbe.dirty(driver), "64 jobs' changes are noted, the CPU not marked yet");
    }

    private static BigWorld.Input input(AEKey key, long amount, AEKey remaining, boolean variants) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, amount)}, 1, remaining, variants);
    }

    private static AEKey key(String name, appeng.api.stacks.AEKeyType type, Object family) {
        AEKey key = new BigWorld.Key(name, type, family, 0, 0);
        KeyIndex.GLOBAL.idOf(key);
        return key;
    }

    private static int id(AEKey key) {
        return KeyIndex.GLOBAL.idOf(key);
    }

    private static IEnergyService energy() {
        return BigWorld.proxy(IEnergyService.class, (m, a) -> a[0]);
    }

    private static IGrid grid() {
        IEnergyService energy = energy();
        return BigWorld.proxy(IGrid.class, (m, a) -> switch (m.getName()) {
            case "getEnergyService" -> energy;
            case "getCraftingService", "getStorageService" -> null;
            default -> throw new AssertionError(m.getName());
        });
    }
}
