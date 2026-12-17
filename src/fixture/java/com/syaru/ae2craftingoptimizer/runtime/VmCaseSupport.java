package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.big.PlannerStats;
import com.syaru.ae2craftingoptimizer.unified.RuntimeHost;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/** Builders and checks shared by the planner engine cases. */
final class VmCaseSupport {
    static final long BUDGET = 20_000_000;

    private VmCaseSupport() {
    }

    static BigWorld.Key item(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, 0, 0);
    }

    static BigWorld.Key fluid(String name) {
        return new BigWorld.Key(name, BigWorld.FLUIDS, null, 0, 0);
    }

    static BigWorld.Input in(AEKey key, long multiplier) {
        return in(key, 1, multiplier);
    }

    static BigWorld.Input in(AEKey key, long template, long multiplier) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, template)}, multiplier, null, false);
    }

    static BigWorld.Pattern pattern(String name, AEKey out, long amount, BigWorld.Input... inputs) {
        return new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(out, amount)}, inputs);
    }

    static BigPlan plan(BigWorld world, AEKey what, BigInteger amount, boolean craftLess, int engines) {
        return plan(world.service, BigStock.of(world.stock), what, amount, craftLess, engines);
    }

    static BigPlan plan(ICraftingService service, BigStock stock, AEKey what, BigInteger amount, boolean craftLess,
            int engines) {
        return new BigCalculation(service, null, stock, what).engines(engines).run(amount, craftLess, BUDGET);
    }

    /** The engines' plan equals the tree planner's, field by field (crafts in order). */
    static BigPlan same(BigWorld world, AEKey what, BigInteger amount, boolean craftLess, String label) {
        BigPlan reference = plan(world, what, amount, craftLess, 0);
        BigPlan engines = plan(world, what, amount, craftLess, BigCalculation.ALL_ENGINES);
        String difference = VmNetworks.difference(reference, engines);
        check(difference == null, label + ": " + difference);
        return engines;
    }

    /**
     * As {@link #same}, and equal to AE2's own {@code CraftingCalculation} when the plan is long-safe: the
     * tree planner field by field (bytes included), the engines in every planned amount.
     */
    static BigPlan sameAsAe2(BigWorld world, AEKey what, long amount, boolean craftLess, String label)
            throws ReflectiveOperationException {
        BigPlan plan = same(world, what, BigInteger.valueOf(amount), craftLess, label);
        check(plan.is(BigPlan.LONG_SAFE), label + ": long-safe");
        ICraftingPlan ae2 = world.ae2(what, amount, craftLess);
        BigPlan tree = plan(world, what, BigInteger.valueOf(amount), craftLess, 0);
        check(ae2.bytes() == tree.ae2Bytes() && BigInteger.valueOf(ae2.bytes()).equals(tree.bytes()),
                label + ": AE2 bytes " + ae2.bytes() + " vs the tree's " + tree.bytes());
        check(ae2.simulation() == plan.is(BigPlan.SIMULATION), label + ": AE2 simulation");
        check(asMap(ae2.usedItems()).equals(VmNetworks.map(plan.items().used())), label + ": AE2 used");
        check(asMap(ae2.missingItems()).equals(VmNetworks.map(plan.items().missing())), label + ": AE2 missing");
        check(asMap(ae2.emittedItems()).equals(VmNetworks.map(plan.items().emitted())), label + ": AE2 emitted");
        Map<IPatternDetails, BigInteger> crafts = new HashMap<>();
        ae2.patternTimes().forEach((details, times) -> crafts.put(details, BigInteger.valueOf(times)));
        check(crafts.equals(new HashMap<>(plan.items().crafts())), label + ": AE2 crafts");
        return plan;
    }

    private static Map<AEKey, BigInteger> asMap(appeng.api.stacks.KeyCounter counter) {
        Map<AEKey, BigInteger> map = new HashMap<>();
        counter.forEach(entry -> map.put(entry.getKey(), BigInteger.valueOf(entry.getLongValue())));
        return map;
    }

    /** How many whole plans the DAG VM made while {@code action} ran. */
    static long wholePlans(Runnable action) {
        long before = PlannerStats.PLANS.sum();
        action.run();
        return PlannerStats.PLANS.sum() - before;
    }

    static long subtrees(Runnable action) {
        long before = PlannerStats.SUBTREES.sum();
        action.run();
        return PlannerStats.SUBTREES.sum() - before;
    }

    static long batches(Runnable action) {
        long before = PlannerStats.BATCHES.sum();
        action.run();
        return PlannerStats.BATCHES.sum() - before;
    }

    /** The fastest of {@code runs} runs of {@code action}, in milliseconds (after as many warm-up runs). */
    static double fastest(int runs, Supplier<?> action) {
        long best = Long.MAX_VALUE;
        for (int i = 0; i < 2 * runs; i++) {
            long start = System.nanoTime();
            action.get();
            long time = System.nanoTime() - start;
            best = i >= runs ? Math.min(best, time) : best;
        }
        return best / 1e6;
    }

    /** A crafting service with ACO's provider generation, delegating to {@code world}'s service. */
    static ICraftingService withGeneration(BigWorld world, AtomicLong generation) {
        Object proxy = Proxy.newProxyInstance(VmCaseSupport.class.getClassLoader(),
                new Class<?>[] {ICraftingService.class, RuntimeHost.class}, (self, method, args) -> {
                    switch (method.getName()) {
                        case "hashCode":
                            return System.identityHashCode(self);
                        case "equals":
                            return self == args[0];
                        case "toString":
                            return "generation service";
                        case "aco$providerGeneration":
                            return generation.get();
                        case "aco$runtime":
                            return null;
                        default:
                            try {
                                return method.invoke(world.service, args);
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                    }
                });
        return (ICraftingService) proxy;
    }

    /** top <- A1 + B1; A_d, B_d <- A_{d+1} + B_{d+1}; A_depth and B_depth are leaves (2^depth paths). */
    record Diamond(BigWorld world, AEKey top, AEKey[] a, AEKey[] b) {
    }

    static Diamond diamond(String prefix, int depth) {
        return diamond(prefix, depth, 0);
    }

    /**
     * As {@link #diamond(String, int)}; with {@code outputs} set, levels divisible by 3 make 3 per craft and
     * levels divisible by 5 make 2 (multi-output patterns whose consumers ask for less than one craft).
     */
    static Diamond diamond(String prefix, int depth, int outputs) {
        BigWorld world = new BigWorld();
        AEKey top = item(prefix + "top");
        AEKey[] a = new AEKey[depth + 1];
        AEKey[] b = new AEKey[depth + 1];
        for (int d = 1; d <= depth; d++) {
            a[d] = item(prefix + "a" + d);
            b[d] = item(prefix + "b" + d);
        }
        world.add(pattern(prefix + "top", top, 1, in(a[1], 1), in(b[1], 1)));
        for (int d = 1; d < depth; d++) {
            long out = outputs == 0 ? 1 : d % 3 == 0 ? 3 : d % 5 == 0 ? 2 : 1;
            world.add(pattern(prefix + "a" + d, a[d], out, in(a[d + 1], 1), in(b[d + 1], 1)));
            world.add(pattern(prefix + "b" + d, b[d], out, in(a[d + 1], 1), in(b[d + 1], 1)));
        }
        return new Diamond(world, top, a, b);
    }
}
