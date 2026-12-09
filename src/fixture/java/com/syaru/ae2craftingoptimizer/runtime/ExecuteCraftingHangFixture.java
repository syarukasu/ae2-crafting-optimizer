package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import java.util.ArrayList;
import java.util.List;

/**
 * The Issue #262 hang ({@code AdvCraftingCPULogic.executeCrafting:181}, {@code machines$inputs}):
 * AE2's {@code tickCraftingLogic} runs {@code executeCrafting} again while a pass pushes anything and
 * operations remain, and every pass extracts the inputs of every task with work left, asks for its
 * providers and reinjects them, whether or not any of its providers can take a push. On a quantum
 * computer with 100,000 operations, one task that pushes one pattern a pass keeps the loop going for
 * 100,000 passes, and 50 tasks whose providers are all full or busy are extracted 5,000,000 times.
 *
 * <p>ACO leaves a task out of the loop once every provider of its pattern was busy or refused it in the
 * tick (dormant) and a task known short of stock (its provider round robin steps are owed and taken
 * modulo the cycle at the end of the tick), so such tasks are extracted at most once a tick. The CPU
 * pushes exactly what AE2 pushes, the provider round robins end where AE2's do, and nothing caps the
 * pushes.</p>
 */
public final class ExecuteCraftingHangFixture {
    private static final AEKeyType ITEMS = FixtureSupport.type("items", 1);
    private static final AEKey X = new FixtureSupport.Key("x", ITEMS);
    private static final AEKey Y = new FixtureSupport.Key("y", ITEMS);
    private static final AEKey BUCKET = new FixtureSupport.Key("bucket", ITEMS);
    private static final int OPS = 100_000;
    private static final int STALLED = 50;

    private ExecuteCraftingHangFixture() {
    }

    public static void main(String[] args) {
        long start = System.nanoTime();
        saturatedSiblingsOnASlowTask();
        saturatedSiblingsOnAFastTask();
        shortSiblingsKeepTheRoundRobin();
        System.out.println("Execute crafting hang fixture passed in " + (System.nanoTime() - start) / 1_000_000
                + " ms (full or busy tasks extracted at most once a tick, pushes and round robins as AE2)");
    }

    /**
     * One slow-path task with a container item pushes one pattern a pass into
     * a machine with room for all: 100,000 passes, as AE2. 50 sibling tasks have stock and only full or
     * busy providers.
     */
    private static void saturatedSiblingsOnASlowTask() {
        Run vanilla = run(false, BUCKET);
        Run aco = run(true, BUCKET);
        CpuWorld.assertSame(vanilla.world, aco.world, "slow task with 50 saturated siblings");
        check(aco.world.opsPerTick.equals(List.of(OPS)), "every operation pushed, as AE2: " + aco.world.opsPerTick);
        check(vanilla.world.passes == OPS && aco.world.passes == OPS, "one push a pass, as AE2: "
                + aco.world.passes);
        check(vanilla.stalledExtractions() == (long) STALLED * OPS, "AE2 extracts every saturated task every pass: "
                + vanilla.stalledExtractions());
        check(aco.maxStalledExtractions() <= 1, "ACO extracts a saturated task at most once a tick: "
                + aco.maxStalledExtractions());
        check(aco.world.providerLookups <= aco.world.passes + STALLED, "and asks for its providers at most once: "
                + aco.world.providerLookups + " lookups in " + aco.world.passes + " passes");
        System.out.println("  slow task, 50 saturated siblings, 100,000 ops: saturated extractions "
                + vanilla.stalledExtractions() + " -> " + aco.stalledExtractions() + ", pushes " + OPS + " as AE2, tick "
                + vanilla.millis + " ms -> " + aco.millis + " ms");
    }

    /**
     * The same with a plain pattern: a job left to its CPU logic (the slow path) runs AE2's own passes, one
     * push a pass, and the saturated siblings still stay out of them.
     */
    private static void saturatedSiblingsOnAFastTask() {
        Run vanilla = run(false, null);
        Run aco = run(true, null);
        CpuWorld.assertSame(vanilla.world, aco.world, "fast task with 50 saturated siblings");
        check(aco.world.passes == vanilla.world.passes && aco.maxStalledExtractions() <= 1,
                "AE2's passes, one extraction each: "
                + aco.world.passes + " passes, " + aco.maxStalledExtractions());
        System.out.println("  plain task, 50 saturated siblings: passes " + vanilla.world.passes + " -> "
                + aco.world.passes + ", saturated extractions " + vanilla.stalledExtractions() + " -> "
                + aco.stalledExtractions() + ", tick " + vanilla.millis + " ms -> " + aco.millis + " ms");
    }

    /** 50 tasks short of stock with three providers each: their round robins end where AE2's do. */
    private static void shortSiblingsKeepTheRoundRobin() {
        for (int ops : new int[] {OPS, OPS + 1, OPS + 2}) {
            CpuWorld vanilla = shortRun(false, ops);
            CpuWorld aco = shortRun(true, ops);
            CpuWorld.assertSame(vanilla, aco, "50 short siblings, " + ops + " ops");
        }
        System.out.println("  50 short siblings with three providers: round robins equal to AE2 over two ticks");
    }

    private static Run run(boolean aco, AEKey container) {
        CpuWorld world = new CpuWorld(aco);
        world.inventory.insert(X, 10_000_000, Actionable.MODULATE);
        world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(X, 1), 1, container)), OPS,
                world.provider(1));
        List<IPatternDetails> stalled = new ArrayList<>();
        for (int i = 0; i < STALLED; i++) {
            CpuWorld.Pattern pattern = world.pattern(out(Y), new CpuWorld.Input(new GenericStack(X, 1), 1, null));
            world.task(pattern, 1000, i % 2 == 0 ? full(world, 100 + i) : busy(world, 100 + i));
            stalled.add(pattern);
        }
        long start = System.nanoTime();
        world.tick(OPS);
        return new Run(world, stalled, (System.nanoTime() - start) / 1_000_000);
    }

    private static CpuWorld shortRun(boolean aco, int ops) {
        CpuWorld world = new CpuWorld(aco);
        world.inventory.insert(X, 10_000_000, Actionable.MODULATE);
        world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(X, 1), 1, BUCKET)), 2L * ops,
                world.provider(1));
        for (int i = 0; i < STALLED; i++) {
            AEKey missing = new FixtureSupport.Key("missing" + i, ITEMS);
            world.task(world.pattern(out(Y), new CpuWorld.Input(new GenericStack(missing, 1), 1, null)), 10,
                    world.provider(1000 + 3L * i), world.provider(1001 + 3L * i), world.provider(1002 + 3L * i));
        }
        world.tick(ops);
        world.tick(ops / 3);
        return world;
    }

    private static CpuWorld.Provider full(CpuWorld world, long position) {
        CpuWorld.Machine machine = new CpuWorld.Machine();
        machine.capacity.put(X, 0L);
        return world.provider(position, machine);
    }

    private static CpuWorld.Provider busy(CpuWorld world, long position) {
        CpuWorld.Machine machine = new CpuWorld.Machine();
        machine.capacity.put(Y, 0L);
        CpuWorld.Provider provider = world.provider(position, machine);
        provider.sendList.put(Y, 1L);
        provider.sendDirection = provider.side;
        return provider;
    }

    private static GenericStack[] out(AEKey key) {
        return new GenericStack[] {new GenericStack(key, 1)};
    }

    private record Run(CpuWorld world, List<IPatternDetails> stalled, long millis) {
        long stalledExtractions() {
            long sum = 0;
            for (IPatternDetails pattern : stalled) {
                sum += world.extractionsByTask.getOrDefault(pattern, 0);
            }
            return sum;
        }

        int maxStalledExtractions() {
            int max = 0;
            for (IPatternDetails pattern : stalled) {
                max = Math.max(max, world.extractionsByTask.getOrDefault(pattern, 0));
            }
            return max;
        }
    }
}
