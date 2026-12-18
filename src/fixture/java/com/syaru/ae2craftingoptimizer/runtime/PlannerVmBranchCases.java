package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.batches;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.diamond;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.fastest;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.in;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.item;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.pattern;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.plan;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.same;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.sameAsAe2;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.subtrees;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.wholePlans;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoDistributionPlan;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

/** Cases 7 to 9 of the planner engines: galloping branches, fail-closed cases, mixed trees. */
final class PlannerVmBranchCases {
    private PlannerVmBranchCases() {
    }

    static void run() throws ReflectiveOperationException {
        galloping();
        failClosed();
        mixedTree();
    }

    /**
     * 7: two patterns for one key; the first exhausts its partial stock, the second makes the rest. Equal to
     * one craft at a time (and to AE2) at 100,000; exact at 10^30, which one at a time could never reach.
     */
    private static void galloping() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey plate = item("plate");
        AEKey iron = item("iron");
        AEKey tin = item("tin");
        BigWorld.Pattern fromIron = pattern("from iron", plate, 1, in(iron, 1));
        BigWorld.Pattern fromTin = pattern("from tin", plate, 1, in(tin, 2));
        world.add(fromIron);
        world.add(fromTin);
        world.stock.add(iron, 30_000);
        world.stock.add(tin, 1_000_000);
        BigInteger order = BigInteger.valueOf(100_000);
        BigPlan single = plan(world, plate, order, false, BigCalculation.DAG_VM);
        BigPlan[] galloped = new BigPlan[1];
        long batches = batches(() -> galloped[0] = plan(world, plate, order, false, BigCalculation.ALL_ENGINES));
        check(VmNetworks.difference(single, galloped[0]) == null, "galloping equals one craft at a time: "
                + VmNetworks.difference(single, galloped[0]));
        check(batches > 0 && batches < 100, "galloping batches: " + batches);
        sameAsAe2(world, plate, 100_000, false, "galloping against AE2");
        check(galloped[0].items().crafts().get(fromIron).equals(BigInteger.valueOf(30_000))
                && galloped[0].items().crafts().get(fromTin).equals(BigInteger.valueOf(70_000)), "branch split");
        double millis = fastest(20, () -> plan(world, plate, order, false, BigCalculation.ALL_ENGINES));
        check(millis < 5, "100,000 over two branches in under 5 ms: " + millis);
        BigInteger huge = BigInteger.TEN.pow(30);
        BigStock stock = BigStock.of(world.stock);
        stock.exact(tin, huge.shiftLeft(1));
        BigPlan wide = VmCaseSupport.plan(world.service, stock, plate, huge, false, BigCalculation.ALL_ENGINES);
        check(!wide.is(BigPlan.TOO_COMPLEX) && !wide.is(BigPlan.SIMULATION)
                && wide.items().crafts().get(fromTin).equals(huge.subtract(BigInteger.valueOf(30_000))),
                "10^30 over two branches is exact");
        double wideMillis = fastest(20, () -> VmCaseSupport.plan(world.service, stock, plate, huge, false,
                BigCalculation.ALL_ENGINES));
        check(wideMillis < 5, "10^30 over two branches in under 5 ms: " + wideMillis);
        System.out.println("  7. galloping: " + batches + " batches for 100,000 (" + millis + " ms), 10^30 in "
                + wideMillis + " ms");
    }

    /** 8: container items, cycles, consumed byproducts and controlling policies keep the tree planner. */
    private static void failClosed() throws ReflectiveOperationException {
        BigWorld containers = new BigWorld();
        AEKey cake = item("cake");
        AEKey milk = item("milk");
        containers.add(pattern("cake", cake, 1, new BigWorld.Input(new GenericStack[] {new GenericStack(milk, 1)}, 3,
                item("bucket"), false)));
        AEKey cow = item("cow");
        containers.add(pattern("milk", milk, 1, in(cow, 1)));
        containers.stock.add(cow, 10);
        expectTree(containers, cake, "container items");
        BigWorld cycle = new BigWorld();
        AEKey a = item("a");
        AEKey b = item("b");
        cycle.add(pattern("a", a, 1, in(b, 1)));
        cycle.add(pattern("b", b, 2, in(a, 1)));
        cycle.stock.add(a, 3);
        expectTree(cycle, a, "a cycle");
        BigWorld byproduct = new BigWorld();
        AEKey top = item("top");
        AEKey dust = item("dust");
        AEKey slag = item("slag");
        AEKey ore = item("ore");
        byproduct.add(pattern("top", top, 1, in(dust, 1), in(slag, 1)));
        byproduct.add(new BigWorld.Pattern("dust", new GenericStack[] {new GenericStack(dust, 1),
                new GenericStack(slag, 1)}, new BigWorld.Input[] {in(ore, 1)}));
        byproduct.stock.add(ore, 5);
        expectTree(byproduct, top, "a byproduct the DAG consumes");
        policy();
        System.out.println("  8. fail-closed: containers, cycles, consumed byproducts and policies stay on the tree");
    }

    private static void expectTree(BigWorld world, AEKey what, String label) throws ReflectiveOperationException {
        long hits = wholePlans(() -> PlannerVmCases.uncheck(() -> sameAsAe2(world, what, 4, false, label)));
        check(hits == 0, label + " is planned by the tree");
    }

    /** A planner session controlling an intermediate output keeps the whole plan (and subtrees) off the VM. */
    private static void policy() {
        BigWorld world = new BigWorld();
        AEKey top = item("top");
        AEKey mid = item("mid");
        world.add(pattern("top", top, 1, in(mid, 2)));
        world.add(pattern("mid", mid, 1, in(item("leaf"), 2)));
        world.stock.add(item("leaf"), 100);
        AcoPlannerSession session = new AcoPlannerSession() {
            @Override
            public boolean blocksAggregate(Object pattern) {
                return false;
            }

            @Override
            public boolean isControlledOutput(Object outputKey) {
                return outputKey == mid;
            }

            @Override
            public Optional<AcoDistributionPlan> distributeDemand(Object outputKey, BigInteger demand,
                    List<Object> candidatePatterns, StockReader availableStockReader) {
                return Optional.empty();
            }
        };
        BigPlan[] plans = new BigPlan[2];
        long whole = wholePlans(() -> plans[0] = policyPlan(world, top, session, BigCalculation.ALL_ENGINES));
        long nodes = subtrees(() -> plans[1] = policyPlan(world, top, session, 0));
        check(whole == 0 && nodes == 0 && VmNetworks.difference(plans[1], plans[0]) == null,
                "a controlled intermediate keeps the plan on the tree");
    }

    private static BigPlan policyPlan(BigWorld world, AEKey top, AcoPlannerSession session, int engines) {
        BigCalculation calculation = new BigCalculation(world.service, null, BigStock.of(world.stock), top)
                .engines(engines);
        calculation.attachPolicySessions(List.of(session));
        return calculation.run(BigInteger.TEN, false, VmCaseSupport.BUDGET);
    }

    /**
     * 9: a root with two patterns (no whole-plan DAG) whose first branch is a deep diamond: the subtree VM
     * plans the diamond per request, galloping batches the branch. Equal to the tree at depth 10; depth 28
     * (2^28 paths per craft) is exact and fast.
     */
    private static void mixedTree() {
        Mixed small = mixed("m", 10, 4);
        long nodes = subtrees(() -> same(small.world(), small.root(), BigInteger.valueOf(9), false, "mixed tree"));
        check(nodes > 0, "the diamond below the multi-pattern root is planned on the subtree VM");
        same(small.world(), small.root(), BigInteger.valueOf(9), true, "mixed tree, craft less");
        Mixed deep = mixed("x", 28, 1000);
        BigInteger order = BigInteger.valueOf(1000);
        BigPlan plan = plan(deep.world(), deep.root(), order, false, BigCalculation.ALL_ENGINES);
        check(!plan.is(BigPlan.TOO_COMPLEX) && plan.items().crafts().get(deep.viaDiamond()).equals(order),
                "depth 28 below a multi-pattern root: every craft through the diamond");
        double millis = fastest(10, () -> plan(deep.world(), deep.root(), order, false, BigCalculation.ALL_ENGINES));
        check(millis < 5, "depth 28 below a multi-pattern root in under 5 ms: " + millis);
        System.out.println("  9. mixed tree: subtree VM equal to the tree at depth 10; depth 28 in " + millis + " ms");
    }

    private record Mixed(BigWorld world, AEKey root, IPatternDetails viaDiamond) {
    }

    /** root <- diamond top (first pattern) or 1 spare (second); the diamond's leaves cover {@code crafts}. */
    private static Mixed mixed(String prefix, int depth, long crafts) {
        VmCaseSupport.Diamond diamond = diamond(prefix, depth);
        BigWorld world = diamond.world();
        AEKey root = item(prefix + "root");
        BigWorld.Pattern viaDiamond = pattern(prefix + "via diamond", root, 1, in(diamond.top(), 1));
        world.add(viaDiamond);
        world.add(pattern(prefix + "via spare", root, 1, in(item(prefix + "spare"), 1)));
        world.stock.add(item(prefix + "spare"), 100);
        long leaves = crafts << (depth - 1);
        world.stock.add(diamond.a()[depth], leaves);
        world.stock.add(diamond.b()[depth], leaves);
        return new Mixed(world, root, viaDiamond);
    }
}
