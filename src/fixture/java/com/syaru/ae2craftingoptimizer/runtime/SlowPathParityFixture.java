package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import mekanism.api.RelativeSide;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import net.minecraft.core.Direction;

/**
 * The slow path (jobs a CPU logic keeps itself) is checked by running the same CPU twice, once as AE2
 * and once with the loop guard ({@link LoopGuard}, {@link PushRefusals}) around every pass, and comparing
 * everything observable: CPU stock, waitingFor, task counts, machine contents and first-touch order,
 * send lists, provider cursors, energy, and the operations used per tick.
 */
public final class SlowPathParityFixture {
    private static final AEKeyType ITEMS = FixtureSupport.type("items", 1);
    private static final AEKeyType FLUIDS = FixtureSupport.type("fluids", 1000);
    private static final AEKey X = new FixtureSupport.Key("x", ITEMS);
    private static final AEKey V = new FixtureSupport.Key("v", ITEMS);
    private static final AEKey Y = new FixtureSupport.Key("y", FLUIDS);
    private static final AEKey Z = new FixtureSupport.Key("z", ITEMS);
    private static final AEKey W = new FixtureSupport.Key("w", ITEMS);
    private static final AEKey TOOL = new FixtureSupport.Key("hammer", ITEMS);
    private static final AEKey DAMAGED = new FixtureSupport.Key("hammer_damaged", ITEMS);
    private static final AEKey CATALYST = new FixtureSupport.Key("catalyst", ITEMS);

    private SlowPathParityFixture() {
    }

    public static void main(String[] args) {
        sameKeySlotsAreSummed();
        nFoldEqualsFractionalFallback();
        energyBound();
        providerFullIsNotAStockWait();
        tasksAndTargets();
        roundRobinProviders();
        gtToolsAndNonStackableSlots();
        stockWaitSkipsOnlyTheExtraction();
        taskCountBound();
        mekanismOutputOnlyFaces();
        chunkGenerationAndSideRebind();
        System.out.println("Slow path parity fixture passed (loop guard equal to AE2, never more passes)");
    }

    private static GenericStack[] out(AEKey key, long amount) {
        return new GenericStack[] {new GenericStack(key, amount)};
    }

    private static CpuWorld.Input in(AEKey key, long amount) {
        return new CpuWorld.Input(new GenericStack(key, 1), amount, null);
    }

    /** Runs AE2 and ACO on identical setups for {@code ticks} ticks and compares the end states. */
    private static CpuWorld[] run(String scenario, int ticks, int operations, Consumer<CpuWorld> setup,
            BiConsumer<CpuWorld, Integer> between) {
        CpuWorld vanilla = new CpuWorld(false);
        CpuWorld guarded = new CpuWorld(true);
        setup.accept(vanilla);
        setup.accept(guarded);
        for (int tick = 0; tick < ticks; tick++) {
            vanilla.tick(operations);
            guarded.tick(operations);
            between.accept(vanilla, tick);
            between.accept(guarded, tick);
        }
        CpuWorld.assertSame(vanilla, guarded, scenario);
        System.out.println("  " + scenario + ": equal to AE2, passes " + vanilla.passes + " -> " + guarded.passes);
        return new CpuWorld[] {vanilla, guarded};
    }

    private static void sameKeySlotsAreSummed() {
        CpuWorld world = new CpuWorld(true);
        FlatPattern flat = FlatPatterns.build(world.pattern(out(Z, 1), in(X, 3), in(X, 4), in(Y, 1000)));
        check(flat.keys().length == 2 && flat.keys()[0] == X && flat.amounts()[0] == 7
                && flat.keys()[1] == Y && flat.amounts()[1] == 1000, "same key in two slots is one summed row");
        check(flat.power() == 7 + 1, "power is the sum over rows divided by the amount per operation");
        check(FlatPatterns.build(world.pattern(out(Z, 1), in(X, 1), in(V, 1))) == FlatPattern.NONE,
                "two keys of one type would share a handler: not flat");
        check(FlatPatterns.build(world.pattern(out(Z, 1), in(X, Long.MAX_VALUE), in(X, 2))) == FlatPattern.NONE,
                "an overflowing sum is not flat");
        check(SinkTargets.takes(SinkTargets.INTERFACE, FlatPatterns.build(world.pattern(out(Z, 1), in(X, 2))))
                && !SinkTargets.takes(SinkTargets.INTERFACE, flat), "an ME interface takes single-key patterns only");
    }

    private static void nFoldEqualsFractionalFallback() {
        CpuWorld[] worlds = run("one task with a fractional stock remainder", 6, 300, world -> {
            CpuWorld.Pattern pattern = world.pattern(out(Z, 1), in(X, 3), in(X, 4), in(Y, 1000));
            world.inventory.insert(X, 2000, Actionable.MODULATE);
            world.inventory.insert(Y, 1_000_000, Actionable.MODULATE);
            world.task(pattern, 500, world.provider(1));
        }, (world, tick) -> world.inventory.insert(X, 701, Actionable.MODULATE));
        check(worlds[1].passes <= worlds[0].passes, "never more passes than AE2");
    }

    private static void energyBound() {
        run("energy-bound pushes", 5, 1000, world -> {
            world.energy.stored = 250;
            world.inventory.insert(X, 100_000, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 2), in(X, 1)), 5000, world.provider(1));
        }, (world, tick) -> world.energy.stored += 101);
    }

    /** A machine that is full refuses the push after a successful extraction: not a stock wait. */
    private static void providerFullIsNotAStockWait() {
        CpuWorld[] worlds = run("provider full", 8, 100, world -> {
            CpuWorld.Provider provider = world.provider(1);
            provider.machine.capacity.put(X, 40L);
            world.inventory.insert(X, 100_000, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 4)), 200, provider);
        }, (world, tick) -> {
            world.allProviders.get(0).machine.contents.clear();
            world.allProviders.get(0).flush();
        });
        CpuWorld.Task task = worlds[1].tasks.values().iterator().next();
        check(task.failedVersion == 0, "a refused push never records a stock failure");
    }

    private static void tasksAndTargets() {
        run("two tasks, two targets", 6, 400, world -> {
            world.inventory.insert(X, 3001, Actionable.MODULATE);
            world.inventory.insert(V, 1999, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 2)), 4000, world.provider(1));
            world.task(world.pattern(out(W, 3), in(V, 1)), 4000, world.provider(2));
        }, (world, tick) -> { });
        CpuWorld[] shared = run("two tasks, one target block", 4, 200, world -> {
            CpuWorld.Machine machine = new CpuWorld.Machine();
            world.inventory.insert(X, 1000, Actionable.MODULATE);
            world.inventory.insert(V, 500, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 2)), 400, world.provider(3, machine));
            world.task(world.pattern(out(W, 1), in(V, 1)), 400, world.provider(3, machine));
        }, (world, tick) -> { });
        check(shared[0].passes == shared[1].passes, "two tasks into one target block: AE2's passes");
    }

    private static void roundRobinProviders() {
        run("three providers in round robin", 5, 500, world -> {
            world.inventory.insert(X, 7777, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 3)), 10_000, world.provider(5), world.provider(6),
                    world.provider(7));
        }, (world, tick) -> world.inventory.insert(X, 333, Actionable.MODULATE));
    }

    /**
     * A tool returned damaged (a container key) keeps the pattern on the slow lane: every insert event
     * and the damaged tools awaited are AE2's own. A non-stackable catalyst slot is pushed as in AE2.
     */
    private static void gtToolsAndNonStackableSlots() {
        CpuWorld[] tools = run("tool with durability", 4, 64, world -> {
            world.inventory.insert(X, 1000, Actionable.MODULATE);
            world.inventory.insert(TOOL, 1000, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 2), new CpuWorld.Input(new GenericStack(TOOL, 1), 1, DAMAGED)),
                    300, world.provider(1));
        }, (world, tick) -> { });
        check(tools[0].allProviders.get(0).machine.events.equals(tools[1].allProviders.get(0).machine.events),
                "the machine sees exactly AE2's inserts, one per push");
        check(tools[0].passes == tools[1].passes, "AE2's passes");
        run("non-stackable catalyst slot", 6, 64, world -> {
            CpuWorld.Provider provider = world.provider(1);
            provider.machine.capacity.put(CATALYST, 1L);
            world.inventory.insert(X, 1000, Actionable.MODULATE);
            world.inventory.insert(CATALYST, 50, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 2), in(CATALYST, 1)), 40, provider);
        }, (world, tick) -> world.allProviders.get(0).machine.contents.clear());
    }

    private static void stockWaitSkipsOnlyTheExtraction() {
        CpuWorld[] worlds = run("stock wait", 12, 200, world -> {
            world.inventory.insert(X, 3, Actionable.MODULATE);
            world.inventory.insert(V, 100_000, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 5)), 50, world.provider(1), world.provider(2));
            world.task(world.pattern(out(W, 1), in(V, 1)), 100_000, world.provider(3));
        }, (world, tick) -> {
            if (tick % 3 == 2) {
                world.inventory.insert(X, 12, Actionable.MODULATE);
            }
        });
        check(worlds[1].extractionAttempts < worlds[0].extractionAttempts,
                "known-failing extractions were answered without an attempt");
    }

    private static void taskCountBound() {
        run("task count bound", 2, 1000, world -> {
            world.inventory.insert(X, 1_000_000, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 1)), 7, world.provider(1));
            world.task(world.pattern(out(W, 1), in(V, 1)), 3, world.provider(2));
            world.inventory.insert(V, 2, Actionable.MODULATE);
        }, (world, tick) -> { });
    }

    /** Output-only faces are never a FastBatch target; energy and input configurations are. */
    private static void mekanismOutputOnlyFaces() {
        FixtureSupport.markBootstrapped();
        ConfigInfo info = new ConfigInfo(() -> Direction.NORTH);
        info.setDataType(DataType.OUTPUT, RelativeSide.FRONT);
        info.setDataType(DataType.OUTPUT_1, RelativeSide.BACK);
        info.setDataType(DataType.OUTPUT_2, RelativeSide.LEFT);
        info.setDataType(DataType.INPUT, RelativeSide.RIGHT);
        info.setDataType(DataType.INPUT_OUTPUT, RelativeSide.TOP);
        check(MekanismFaces.outputOnly(TransmissionType.ITEM, info, RelativeSide.FRONT), "OUTPUT face");
        check(MekanismFaces.outputOnly(TransmissionType.FLUID, info, RelativeSide.BACK), "OUTPUT_1 face");
        check(MekanismFaces.outputOnly(TransmissionType.GAS, info, RelativeSide.LEFT), "OUTPUT_2 face");
        check(!MekanismFaces.outputOnly(TransmissionType.ITEM, info, RelativeSide.RIGHT), "INPUT face");
        check(!MekanismFaces.outputOnly(TransmissionType.ITEM, info, RelativeSide.TOP), "INPUT_OUTPUT face");
        check(!MekanismFaces.outputOnly(TransmissionType.ENERGY, info, RelativeSide.FRONT), "energy is ignored");
        check(!MekanismFaces.outputOnly(TransmissionType.ITEM, null, RelativeSide.FRONT), "no config: not output");
    }

    private static void chunkGenerationAndSideRebind() {
        TargetVerdict verdict = new TargetVerdict();
        int generation = AcoChunkGen.next();
        check(verdict.stale(Direction.NORTH, generation), "first use classifies");
        check(!verdict.stale(Direction.NORTH, generation), "same side, same chunk generation: cached");
        int bumped = AcoChunkGen.next();
        check(bumped != generation && verdict.stale(Direction.NORTH, bumped), "block or side-config change: rebind");
        check(verdict.stale(Direction.EAST, bumped), "another active side: rebind");
        check(!verdict.stale(Direction.EAST, bumped), "and cached again");
    }
}
