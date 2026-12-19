package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingPlan;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.VmPlans;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

/**
 * The networks behind 3.0.2 Part C's verdict (README): in each, AE2's plan depends on the order its tree requests keys
 * (the tree's depth-first order), not only on how much of each key the plan needs, so no plan that adds the requests of
 * a key up (the DAG VM's, or an {@code EXTERNAL} node fed the sum) can equal AE2's in general:
 * <ol>
 *   <li>a key with two patterns, the second of which gives back the first one's input as a byproduct, requested on two
 *       paths: AE2 starts each request at the first pattern again;</li>
 *   <li>a byproduct one input of the root consumes: whether it is there depends on which input AE2 requests first;</li>
 *   <li>a substitute that another branch's craft leaves over: whether the slot drains it or crafts its own input
 *       depends on which branch AE2 requests first.</li>
 * </ol>
 * In each, ACO's planner (whichever engine takes it: the tree planner, with the VM for the subtrees it may plan) equals
 * AE2's own calculation, in both orders where the order matters.
 */
public final class HybridBoundaryFixture {
    private static final long BUDGET = 400_000;
    private static int ids = 500;

    private HybridBoundaryFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        byproductRefillsFirstPattern();
        byproductOrder(true);
        byproductOrder(false);
        leftoverSubstitute(true);
        leftoverSubstitute(false);
        System.out.println("Hybrid boundary fixture passed (two patterns refilled by a byproduct, a byproduct and a "
                + "leftover substitute in both request orders: ACO's plans equal AE2's)");
    }

    private static AEKey key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, ids++, 0);
    }

    private static BigWorld.Input one(AEKey... possible) {
        GenericStack[] stacks = new GenericStack[possible.length];
        for (int i = 0; i < possible.length; i++) {
            stacks[i] = new GenericStack(possible[i], 1);
        }
        return new BigWorld.Input(stacks, 1, null, false);
    }

    private static BigWorld.Pattern pattern(String name, GenericStack[] outputs, BigWorld.Input... inputs) {
        return new BigWorld.Pattern(name, outputs, inputs);
    }

    private static GenericStack[] out(AEKey key, long amount) {
        return new GenericStack[] {new GenericStack(key, amount)};
    }

    /**
     * R needs A and B, each needs 2 M. M is made from C (pattern 1) or from D, which also gives back a C (pattern 2);
     * one C in stock. AE2 makes the first M of each request from a C: 2 crafts of each pattern. A sum of 4 would make
     * one M from a C, then three by the second pattern.
     */
    private static void byproductRefillsFirstPattern() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey m = key("m");
        AEKey c = key("c");
        AEKey d = key("d");
        world.add(pattern("r", out(r, 1), one(a), one(b)));
        world.add(pattern("a", out(a, 1), new BigWorld.Input(new GenericStack[] {new GenericStack(m, 2)}, 1, null, false)));
        world.add(pattern("b", out(b, 1), new BigWorld.Input(new GenericStack[] {new GenericStack(m, 2)}, 1, null, false)));
        world.add(pattern("m1", out(m, 1), one(c)));
        world.add(pattern("m2", new GenericStack[] {new GenericStack(m, 1), new GenericStack(c, 1)}, one(d)));
        world.stock.add(c, 1);
        world.stock.add(d, 10);
        ICraftingPlan ae2 = equal(world, r, "two patterns refilled by a byproduct");
        check(crafts(ae2, "m1") == 2 && crafts(ae2, "m2") == 2, "AE2 starts each request of M at its first pattern: "
                + ae2.patternTimes());
    }

    /**
     * R needs A then B (or B then A); B's craft also gives a Z, which A needs and could craft from F. AE2 lists a pattern
     * under every output it gives, so Z's own pattern is added first: it is the one AE2 tries first for Z (with B's
     * first, A's request of Z would craft a B, whose B the root then takes, in either order).
     */
    private static void byproductOrder(boolean consumerFirst) throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey z = key("z");
        world.add(consumerFirst ? pattern("r", out(r, 1), one(a), one(b)) : pattern("r", out(r, 1), one(b), one(a)));
        world.add(pattern("a", out(a, 1), one(z)));
        AEKey f = key("f");
        world.add(pattern("z", out(z, 1), one(f)));
        AEKey e = key("e");
        world.add(pattern("b", new GenericStack[] {new GenericStack(b, 1), new GenericStack(z, 1)}, one(e)));
        world.stock.add(e, 1);
        world.stock.add(f, 1);
        ICraftingPlan ae2 = equal(world, r, "a byproduct, consumer " + (consumerFirst ? "first" : "last"));
        check(crafts(ae2, "z") == (consumerFirst ? 1L : 0L), "AE2 crafts Z only when A comes first: " + ae2.patternTimes());
    }

    /**
     * R needs T then X (or X then T). T needs an S, crafted 4 at a time; X's slot takes P or S, P crafted from H. AE2
     * drains the 3 leftover S into X when T comes first, and crafts a P otherwise.
     */
    private static void leftoverSubstitute(boolean producerFirst) throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey t = key("t");
        AEKey x = key("x");
        AEKey s = key("s");
        AEKey p = key("p");
        world.add(producerFirst ? pattern("r", out(r, 1), one(t), one(x)) : pattern("r", out(r, 1), one(x), one(t)));
        world.add(pattern("t", out(t, 1), one(s)));
        AEKey g = key("g");
        world.add(pattern("s", out(s, 4), one(g)));
        world.add(pattern("x", out(x, 1), one(p, s)));
        AEKey h = key("h");
        world.add(pattern("p", out(p, 1), one(h)));
        world.stock.add(g, 1);
        world.stock.add(h, 1);
        ICraftingPlan ae2 = equal(world, r, "a leftover substitute, producer " + (producerFirst ? "first" : "last"));
        check(crafts(ae2, "p") == (producerFirst ? 0L : 1L), "AE2 crafts P only when X comes first: " + ae2.patternTimes());
    }

    /** ACO's plan of one {@code root} equals AE2's; AE2's plan. */
    private static ICraftingPlan equal(BigWorld world, AEKey root, String label) throws ReflectiveOperationException {
        BigPlan ours = new BigCalculation(world.service, null, BigStock.of(world.stock), root)
                .run(BigInteger.ONE, false, BUDGET);
        check(!ours.is(BigPlan.TOO_COMPLEX) && ours.is(BigPlan.LONG_SAFE), label + ": ACO plans it");
        ICraftingPlan ae2 = world.ae2(root, 1, false);
        CraftingPlan built = VmPlans.build(world.calculation(root, 1, false), ours);
        check(ae2.simulation() == built.simulation(), label + ": simulation");
        check(map(ae2.usedItems()).equals(map(built.usedItems())), label + ": used " + map(ae2.usedItems()) + " / "
                + map(built.usedItems()));
        check(map(ae2.missingItems()).equals(map(built.missingItems())), label + ": missing");
        check(new HashMap<IPatternDetails, Long>(ae2.patternTimes()).equals(new HashMap<>(built.patternTimes())),
                label + ": crafts " + ae2.patternTimes() + " / " + built.patternTimes());
        return ae2;
    }

    private static long crafts(ICraftingPlan plan, String name) {
        long total = 0;
        for (Map.Entry<IPatternDetails, Long> entry : plan.patternTimes().entrySet()) {
            total += entry.getKey().toString().equals(name) ? entry.getValue() : 0L;
        }
        return total;
    }

    private static Map<AEKey, Long> map(KeyCounter counter) {
        Map<AEKey, Long> amounts = new HashMap<>();
        for (Object2LongMap.Entry<AEKey> entry : counter) {
            if (entry.getLongValue() != 0) {
                amounts.put(entry.getKey(), entry.getLongValue());
            }
        }
        return amounts;
    }
}
