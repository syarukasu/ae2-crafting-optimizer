package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.diamond;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.fastest;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.fluid;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.in;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.item;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.pattern;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.plan;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.same;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.sameAsAe2;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.wholePlans;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import java.math.BigInteger;

/** Cases 1 to 6 of the planner engines: diamonds, substitutes, long promotion, surplus, emitters, stock. */
final class PlannerVmCases {
    private static final BigInteger TWO = BigInteger.TWO;

    private PlannerVmCases() {
    }

    static void run() throws ReflectiveOperationException {
        deepDiamond();
        substitutes();
        longPromotion();
        sharedSurplus();
        emitters();
        partialStock();
    }

    /** 1: a diamond of depth 30 (2^30 tree paths) on the DAG VM, exact; equal to the tree and AE2 at depth 12. */
    private static void deepDiamond() throws ReflectiveOperationException {
        VmCaseSupport.Diamond small = diamond("s", 12);
        long hits = wholePlans(() -> uncheck(() -> sameAsAe2(small.world(), small.top(), 7, false, "diamond 12")));
        check(hits == 1, "the depth-12 diamond is planned on the VM");
        VmCaseSupport.Diamond deep = diamond("d", 30);
        BigPlan plan = plan(deep.world(), deep.top(), BigInteger.valueOf(3), false, BigCalculation.ALL_ENGINES);
        BigInteger n = BigInteger.valueOf(3);
        BigInteger nodes = BigInteger.valueOf(61);
        BigInteger bytes = n.multiply(TWO.pow(31).subtract(BigInteger.ONE)).add(n.multiply(TWO.pow(30)
                .subtract(BigInteger.ONE))).add(nodes.shiftLeft(3));
        check(plan.is(BigPlan.LONG_SAFE) && plan.is(BigPlan.SIMULATION) && plan.bytes().equals(bytes),
                "depth 30: exact bytes over the 61 keys of the plan, " + plan.bytes() + " vs " + bytes);
        check(plan.items().missing().get(deep.a()[30]).equals(n.shiftLeft(29)), "depth 30: leaf demand 3 * 2^29");
        double millis = fastest(20, () -> plan(deep.world(), deep.top(), n, false, BigCalculation.ALL_ENGINES));
        check(millis < 5, "depth 30 is planned in under 5 ms: " + millis);
        BigInteger huge = BigInteger.TEN.pow(300);
        BigPlan wide = plan(deep.world(), deep.top(), huge, false, BigCalculation.ALL_ENGINES);
        check(!wide.is(BigPlan.LONG_SAFE) && wide.items().missing().get(deep.b()[30]).equals(huge.shiftLeft(29)),
                "depth 30 at 10^300: exact leaf demand");
        System.out.println("  1. diamond: depth 30 (2^30 tree paths) in " + millis + " ms, exact at 10^300");
        sharedStockAndSurplus();
    }

    /**
     * 1b: a depth-30 diamond whose shared intermediates hold partial stock and whose multi-output patterns
     * (3 and 2 per craft) feed consumers asking for less than one craft: AE2's request order decides which
     * tree node takes the stock or the surplus, not how much is crafted. The DAG VM plans it whole, equal
     * in every amount to the tree planner (full stock at level 18 keeps the tree's run finite), in under 5 ms.
     */
    private static void sharedStockAndSurplus() {
        VmCaseSupport.Diamond capped = diamond("c", 30, 1);
        stockLevels(capped, true);
        BigInteger order = BigInteger.valueOf(500);
        long[] uses = new long[2];
        uses[0] = wholePlans(() -> uses[1] = VmCaseSupport.subtrees(() -> same(capped.world(), capped.top(), order,
                false, "depth 30, partial stock and surplus")));
        check(uses[0] == 1 && uses[1] == 0, "partial stock and surplus are planned whole on the VM");
        VmCaseSupport.Diamond open = diamond("o", 30, 1);
        stockLevels(open, false);
        BigPlan[] plan = new BigPlan[1];
        BigInteger large = BigInteger.valueOf(100_000);
        long whole = wholePlans(() -> plan[0] = plan(open.world(), open.top(), large, false,
                BigCalculation.ALL_ENGINES));
        check(whole == 1 && plan[0].is(BigPlan.SIMULATION) && plan[0].items().missing().get(open.a()[30]).signum() > 0,
                "the open depth-30 diamond is planned whole on the VM, down to its leaves: " + whole + " "
                        + plan[0].items().crafts().size() + " " + VmNetworks.map(plan[0].items().missing()));
        double millis = fastest(20, () -> plan(open.world(), open.top(), large, false, BigCalculation.ALL_ENGINES));
        check(millis < 5, "depth 30 with partial stock and surplus in under 5 ms: " + millis);
        System.out.println("  1b. shared partial stock and multi-output surplus: whole plan on the VM, equal to the tree"
                + " (capped), depth 30 in " + millis + " ms");
    }

    /** Partial stock on shared levels 4, 9 and 13; with {@code cap}, enough at level 18 for every request. */
    private static void stockLevels(VmCaseSupport.Diamond diamond, boolean cap) {
        for (int level : new int[] {4, 9, 13}) {
            diamond.world().stock.add(diamond.a()[level], 700L * level);
            diamond.world().stock.add(diamond.b()[level], 300L * level);
        }
        if (cap) {
            diamond.world().stock.add(diamond.a()[18], 1L << 40);
            diamond.world().stock.add(diamond.b()[18], 1L << 40);
        }
    }

    /**
     * 2: substitutes (two possible inputs, and a fluid template of 1000 mB as AE2's substituteFluids
     * crafting patterns encode it) stay on the VM while no substitute is in stock, and leave it when one is.
     */
    private static void substitutes() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey top = item("chest");
        AEKey oak = item("oak");
        AEKey spruce = item("spruce");
        AEKey log = item("log");
        AEKey water = fluid("water");
        AEKey bucket = item("water_bucket");
        AEKey clay = item("clay");
        world.add(pattern("chest", top, 1, new BigWorld.Input(new GenericStack[] {new GenericStack(oak, 1),
                new GenericStack(spruce, 1)}, 8, null, false), in(clay, 1)));
        world.add(pattern("oak", oak, 4, in(log, 1)));
        world.add(pattern("clay", clay, 1, new BigWorld.Input(new GenericStack[] {new GenericStack(water, 1000),
                new GenericStack(bucket, 1)}, 1, null, false), in(item("dirt"), 1)));
        world.stock.add(log, 100);
        world.stock.add(water, 50_000);
        long clean = wholePlans(() -> uncheck(() -> sameAsAe2(world, top, 9, false, "no substitute in stock")));
        check(clean == 1, "substitute slots without substitute stock are planned on the VM");
        world.stock.add(spruce, 5);
        BigPlan[] plan = new BigPlan[1];
        long active = wholePlans(() -> uncheck(() -> plan[0] = sameAsAe2(world, top, 9, false, "spruce in stock")));
        check(active == 0 && plan[0].items().used().get(spruce).equals(BigInteger.valueOf(5)),
                "a substitute in stock sends the plan to the tree, which takes it first");
        System.out.println("  2. substitutes: VM without substitute stock, tree (equal) with it");
    }

    /** 3: the long pass, and its promotion to the exact pass at and beyond the long range. */
    private static void longPromotion() {
        VmCaseSupport.Diamond diamond = diamond("l", 6);
        diamond.world().stock.add(diamond.a()[6], Long.MAX_VALUE);
        BigInteger max = BigInteger.valueOf(Long.MAX_VALUE);
        BigInteger[] amounts = {BigInteger.valueOf(1000), max.shiftRight(6), max.shiftRight(5), max.subtract(BigInteger.ONE),
                max, max.add(BigInteger.ONE), BigInteger.TEN.pow(50), BigInteger.TEN.pow(300), BigInteger.TEN.pow(1024)};
        for (BigInteger amount : amounts) {
            long hits = wholePlans(() -> same(diamond.world(), diamond.top(), amount, false, "amount " + amount));
            check(hits == 1, "amount " + amount + " is planned on the VM");
        }
        System.out.println("  3. long fast path and exact promotion: equal from 1000 to 10^1024");
    }

    /** 4: one multi-output pattern feeding two consumers: AE2's surplus reuse. */
    private static void sharedSurplus() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey top = item("top");
        AEKey left = item("left");
        AEKey right = item("right");
        AEKey stick = item("stick");
        world.add(pattern("top", top, 1, in(left, 3), in(right, 5)));
        world.add(pattern("left", left, 1, in(stick, 1)));
        world.add(pattern("right", right, 1, in(stick, 1)));
        AEKey plank = item("plank");
        world.add(pattern("stick", stick, 4, in(plank, 2)));
        world.stock.add(plank, 30);
        long two = wholePlans(() -> uncheck(() -> sameAsAe2(world, top, 2, false, "surplus, every request crafts")));
        long one = wholePlans(() -> uncheck(() -> sameAsAe2(world, top, 1, false, "surplus, order decides")));
        check(two == 1 && one == 1, "surplus: planned on the VM whatever the requests' order");
        System.out.println("  4. surplus reuse across consumers: equal to AE2 on the VM");
    }

    /** 5: a level emitter is terminal: its patterns (here a cycle back to the root) are never expanded. */
    private static void emitters() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey top = item("top");
        AEKey signal = item("signal");
        AEKey mid = item("mid");
        world.add(pattern("top", top, 1, in(signal, 2), in(mid, 1)));
        world.add(pattern("signal", signal, 1, in(top, 1)));
        AEKey ore = item("ore");
        world.add(pattern("mid", mid, 1, in(ore, 3)));
        world.emitters.add(signal);
        world.stock.add(signal, 3);
        world.stock.add(ore, 1000);
        long hits = wholePlans(() -> uncheck(() -> sameAsAe2(world, top, 10, false, "emitter")));
        check(hits == 1, "an emitter masking a cycle is planned on the VM");
        System.out.println("  5. level emitters: terminal, equal to AE2");
    }

    /** 6: partial stock with missing items (simulation) and the craft-less binary search. */
    private static void partialStock() throws ReflectiveOperationException {
        VmCaseSupport.Diamond diamond = diamond("p", 5);
        BigWorld world = diamond.world();
        world.stock.add(diamond.a()[5], 37);
        world.stock.add(diamond.b()[5], 500);
        world.stock.add(diamond.a()[2], 1);
        BigPlan simulated = sameAsAe2(world, diamond.top(), 9, false, "partial stock, simulation");
        check(simulated.is(BigPlan.SIMULATION), "the plan is a simulation");
        BigPlan less = sameAsAe2(world, diamond.top(), 9, true, "partial stock, craft less");
        check(!less.is(BigPlan.SIMULATION) && less.amount().compareTo(BigInteger.valueOf(9)) < 0,
                "craft less finds a smaller amount: " + less.amount());
        BigStock stock = BigStock.of(world.stock);
        check(VmCaseSupport.plan(world.service, stock, diamond.top(), BigInteger.valueOf(4), true,
                BigCalculation.ALL_ENGINES).amount().signum() > 0, "craft less plans");
        System.out.println("  6. partial stock: simulation and craft less equal to AE2 (found " + less.amount() + ")");
    }

    interface Checked {
        Object run() throws ReflectiveOperationException;
    }

    static void uncheck(Checked action) {
        try {
            action.run();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
