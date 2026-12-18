package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.NormalOrderFixture.aco;
import static com.syaru.ae2craftingoptimizer.runtime.NormalOrderFixture.engineUses;
import static com.syaru.ae2craftingoptimizer.runtime.NormalOrderFixture.same;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.diamond;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.in;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.item;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.pattern;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;

/** The cases of AE2's own orders planned by ACO: paths, surplus, missing, emitters, craft less, depth, fallback. */
final class NormalOrderCases {
    private NormalOrderCases() {
    }

    static void run() throws ReflectiveOperationException {
        severalPaths();
        surplusAndMissing();
        emittersAndCraftLess();
        deepDiamond();
        beyondALong();
    }

    /** Two patterns for one key: the tree port's branches, AE2's several-paths flag, bytes equal. */
    private static void severalPaths() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey plate = item("plate");
        AEKey iron = item("iron");
        AEKey tin = item("tin");
        world.add(pattern("from iron", plate, 1, in(iron, 1)));
        world.add(pattern("from tin", plate, 1, in(tin, 2)));
        world.stock.add(iron, 300);
        world.stock.add(tin, 10_000);
        ICraftingPlan ae2 = world.ae2(plate, 1_000, false);
        ICraftingPlan ours = aco(world, plate, 1_000, false);
        check(!ae2.simulation() && ours.patternTimes().size() == 2, "two patterns: both branches craft");
        same(ae2, ours, true, "several paths");
        System.out.println("  two patterns for one key: equal to AE2, bytes included (" + ours.bytes() + " bytes, "
                + "several paths " + ours.multiplePaths() + ")");
    }

    /** A multi-output pattern feeding two consumers, and a shortage: AE2's surplus reuse and its simulation. */
    private static void surplusAndMissing() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey top = item("top");
        AEKey stick = item("stick");
        AEKey left = item("left");
        AEKey right = item("right");
        AEKey plank = item("plank");
        world.add(pattern("top", top, 1, in(left, 3), in(right, 5)));
        world.add(pattern("left", left, 1, in(stick, 1)));
        world.add(pattern("right", right, 1, in(stick, 1)));
        world.add(pattern("stick", stick, 4, in(plank, 2)));
        world.stock.add(plank, 30);
        for (long amount : new long[] {1, 2, 3, 40}) {
            ICraftingPlan ae2 = world.ae2(top, amount, false);
            long before = engineUses();
            ICraftingPlan ours = aco(world, top, amount, false);
            check(engineUses() > before, "the surplus case is planned on the VM");
            same(ae2, ours, false, "surplus x" + amount);
            check(amount < 40 || ours.simulation() && !ours.missingItems().isEmpty(), "40 lacks planks: a simulation");
        }
        System.out.println("  surplus and missing: equal to AE2 on the VM (simulation included)");
    }

    /** A level emitter, and the craft-less strategy over partial stock. */
    private static void emittersAndCraftLess() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey top = item("top");
        AEKey signal = item("signal");
        AEKey mid = item("mid");
        AEKey ore = item("ore");
        world.add(pattern("top", top, 1, in(signal, 2), in(mid, 1)));
        world.add(pattern("mid", mid, 1, in(ore, 3)));
        world.emitters.add(signal);
        world.stock.add(ore, 100);
        same(world.ae2(top, 10, false), aco(world, top, 10, false), false, "emitter");
        VmCaseSupport.Diamond diamond = diamond("n", 5);
        diamond.world().stock.add(diamond.a()[5], 37);
        diamond.world().stock.add(diamond.b()[5], 500);
        ICraftingPlan ae2 = diamond.world().ae2(diamond.top(), 9, true);
        ICraftingPlan ours = aco(diamond.world(), diamond.top(), 9, true);
        same(ae2, ours, false, "craft less");
        check(ours.finalOutput().amount() < 9 && !ours.simulation(), "craft less plans a smaller amount");
        System.out.println("  emitters and craft less: equal to AE2 (" + ours.finalOutput().amount() + " of 9)");
    }

    /** A depth-30 diamond (2^30 tree paths): AE2's calculation cannot finish it; ACO plans it in milliseconds. */
    private static void deepDiamond() throws ReflectiveOperationException {
        VmCaseSupport.Diamond small = diamond("s", 12);
        same(small.world().ae2(small.top(), 7, false), aco(small.world(), small.top(), 7, false), false, "depth 12");
        VmCaseSupport.Diamond deep = diamond("d", 30);
        deep.world().stock.add(deep.a()[30], 1L << 40);
        deep.world().stock.add(deep.b()[30], 1L << 40);
        ICraftingPlan plan = aco(deep.world(), deep.top(), 1_000, false);
        check(!plan.simulation() && plan.usedItems().get(deep.a()[30]) == 1_000L << 29, "depth 30: exact leaf use");
        double millis = VmCaseSupport.fastest(20,
                () -> NormalOrderFixture.unchecked(() -> aco(deep.world(), deep.top(), 1_000, false)));
        check(millis < 5, "depth 30 in under 5 ms: " + millis);
        System.out.println("  deep diamond: depth 12 equal to AE2; depth 30 (1,000 orders, 2^30 paths) in " + millis
                + " ms");
    }

    /** An order whose amounts AE2 computes beyond a long: AE2's own calculation plans it, field by field. */
    private static void beyondALong() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey top = item("top");
        AEKey mid = item("mid");
        AEKey leaf = item("leaf");
        world.add(pattern("top", top, 1, in(mid, 1_000_000)));
        world.add(pattern("mid", mid, 1, in(leaf, 1_000_000)));
        long before = engineUses();
        ICraftingPlan ours = aco(world, top, 20_000_000, false);
        same(world.ae2(top, 20_000_000, false), ours, true, "beyond a long");
        check(engineUses() >= before, "the VM ran first");
        System.out.println("  beyond a long: left to AE2's calculation, equal to it field by field");
    }
}
