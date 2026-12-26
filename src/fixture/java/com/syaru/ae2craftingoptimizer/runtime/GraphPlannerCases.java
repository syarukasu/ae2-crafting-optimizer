package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.add;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.crafts;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.in;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.key;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.out;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoDistributionPlan;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerSession;
import com.syaru.ae2mrp.pattern.ControlPattern;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The graph planner's strategies and seams: CRAFT_LESS's binary search and a simulation's missing items, a planner
 * policy's split of a key's demand between its patterns (contract 4), and the graph cache (reused within a provider
 * generation, dropped on the next; a subset snapshot plans as the whole stock does, and is marked stale under a newer
 * generation).
 */
final class GraphPlannerCases {
    private GraphPlannerCases() {
    }

    static void run() {
        craftLessAndSimulation();
        policySplit();
        composite(false);
        composite(true);
        generation();
        subsets();
        stale();
    }

    private static BigPlan plan(ICraftingService service, BigStock stock, AEKey what, BigInteger amount,
            boolean craftLess) {
        return new BigCalculation(service, null, stock, what).run(amount, craftLess);
    }

    /** 7 leaves in stock, 2 per top: CRAFT_LESS plans 3 tops; the simulation of 5 lacks 3 leaves. */
    private static void craftLessAndSimulation() {
        BigWorld world = new BigWorld();
        AEKey top = key("top");
        AEKey leaf = key("leaf");
        add(world, "top", out(top, 1), in(leaf, 2));
        world.stock.add(leaf, 7);
        BigPlan less = plan(world.service, BigStock.of(world.stock), top, BigInteger.valueOf(5), true);
        check(less.known() && !less.is(BigPlan.SIMULATION) && less.amount().intValueExact() == 3,
                "CRAFT_LESS plans the 3 tops the stock affords: " + less.amount());
        BigPlan simulated = plan(world.service, BigStock.of(world.stock), top, BigInteger.valueOf(5), false);
        check(simulated.is(BigPlan.SIMULATION) && simulated.items().missing().get(leaf).intValueExact() == 3,
                "the simulation of 5 lacks 3 leaves: " + simulated.items().missing().entries());
        System.out.println("  CRAFT_LESS and simulation: 3 of 5 planned, 3 leaves missing");
    }

    /** A policy controls M (two patterns) and splits 10 as 3 by the second and 7 by the first. */
    private static void policySplit() {
        BigWorld world = new BigWorld();
        AEKey top = key("ptop");
        AEKey m = key("pm");
        add(world, "ptop", out(top, 1), in(m, 10));
        add(world, "pm1", out(m, 1), in(key("pl1"), 1));
        add(world, "pm2", out(m, 1), in(key("pl2"), 1));
        IPatternDetails first = world.patterns.get(m).get(0);
        IPatternDetails second = world.patterns.get(m).get(1);
        world.stock.add(world.patterns.get(m).get(0).getInputs()[0].getPossibleInputs()[0].what(), 100);
        world.stock.add(world.patterns.get(m).get(1).getInputs()[0].getPossibleInputs()[0].what(), 100);
        BigCalculation calculation = new BigCalculation(world.service, null, BigStock.of(world.stock), top);
        calculation.attachPolicySessions(List.of(session(m, Map.of(first, BigInteger.valueOf(7), second,
                BigInteger.valueOf(3)))));
        BigPlan plan = calculation.run(BigInteger.ONE, false);
        check(plan.known() && !plan.is(BigPlan.SIMULATION) && crafts(plan, "pm1") == 7 && crafts(plan, "pm2") == 3,
                "the policy's split: " + plan.items().crafts());
        System.out.println("  planner policy: 7 by the first pattern, 3 by the second, as the policy split them");
    }

    /** A composite pattern crafts nothing itself: its key is made by the other patterns, split where its policy is there. */
    private static void composite(boolean policy) {
        BigWorld world = new BigWorld();
        AEKey top = key("ctop" + policy);
        AEKey m = key("cm" + policy);
        AEKey leaf1 = key("cl1" + policy);
        AEKey leaf2 = key("cl2" + policy);
        String one = "cm1" + policy;
        String two = "cm2" + policy;
        add(world, "ctop" + policy, out(top, 1), in(m, 10));
        add(world, one, out(m, 1), in(leaf1, 1));
        add(world, two, out(m, 1), in(leaf2, 1));
        IPatternDetails first = world.patterns.get(m).get(0);
        IPatternDetails second = world.patterns.get(m).get(1);
        world.patterns.get(m).add(0, new ControlPattern(new GenericStack(m, 1)) { });
        world.stock.add(leaf1, 100);
        world.stock.add(leaf2, 100);
        BigCalculation calculation = new BigCalculation(world.service, null, BigStock.of(world.stock), top);
        if (policy) {
            calculation.attachPolicySessions(List.of(session(m, Map.of(first, BigInteger.valueOf(6), second,
                    BigInteger.valueOf(4)))));
        }
        BigPlan plan = calculation.run(BigInteger.ONE, false);
        check(plan.known() && !plan.is(BigPlan.SIMULATION) && plan.items().crafts().size() == (policy ? 3 : 2)
                && crafts(plan, one) == (policy ? 6 : 10), "nothing is made of a composite pattern: " + plan.items().crafts());
        System.out.println("  composite pattern: never crafted, " + (policy ? "split 6 and 4 by its policy" : "no policy"));
    }

    private static AcoPlannerSession session(AEKey controlled, Map<Object, BigInteger> split) {
        return new AcoPlannerSession() {
            @Override
            public boolean blocksAggregate(Object pattern) {
                return false;
            }

            @Override
            public boolean isControlledOutput(Object outputKey) {
                return outputKey == controlled;
            }

            @Override
            public Optional<AcoDistributionPlan> distributeDemand(Object outputKey, BigInteger demand,
                    List<Object> candidatePatterns, StockReader availableStockReader) {
                check(demand.intValueExact() == 10 && candidatePatterns.size() == 2, "the policy sees the demand");
                return Optional.of(new AcoDistributionPlan(split, true));
            }
        };
    }

    /** A graph is reused while the provider generation stands, and dropped when it changes. */
    private static void generation() {
        BigWorld world = new BigWorld();
        AEKey top = key("gtop");
        AEKey mid = key("gmid");
        add(world, "gmid", out(mid, 1), in(key("gleaf"), 1));
        add(world, "gtop v1", out(top, 1), in(mid, 2));
        IPatternDetails first = world.patterns.get(top).get(0);
        AtomicLong generation = new AtomicLong();
        ICraftingService service = withGeneration(world, generation);
        BigPlan before = plan(service, BigStock.of(world.stock), top, BigInteger.TEN, false);
        world.patterns.remove(top);
        add(world, "gtop v2", out(top, 1), in(mid, 5));
        IPatternDetails second = world.patterns.get(top).get(0);
        BigPlan cached = plan(service, BigStock.of(world.stock), top, BigInteger.TEN, false);
        check(before.items().crafts().containsKey(first) && cached.items().crafts().containsKey(first),
                "the graph is reused while the provider generation stands");
        generation.incrementAndGet();
        BigPlan after = plan(service, BigStock.of(world.stock), top, BigInteger.TEN, false);
        check(after.items().crafts().containsKey(second) && !after.items().crafts().containsKey(first),
                "a new provider generation drops the old graphs");
        System.out.println("  graph cache: reused within a generation, dropped on the next");
    }

    /** On random networks, a plan on the subset snapshot equals the plan on the whole stock. */
    private static void subsets() {
        int compared = 0;
        for (int seed = 1; seed <= 1500; seed++) {
            Random random = new Random(seed);
            VmNetworks.Generated network = VmNetworks.generate(random);
            AEKey what = network.keys().get(random.nextInt(Math.min(3, network.keys().size())));
            BigInteger amount = BigInteger.valueOf(1 + random.nextInt(200));
            ICraftingService service = withGeneration(network.world(), new AtomicLong());
            BigPlan reference = plan(service, BigStock.of(network.world().stock), what, amount, false);
            BigStock subset = BigStock.snapshot(service, network.world().stock, what, false);
            BigPlan onSubset = plan(service, subset, what, amount, false);
            check(same(reference, onSubset), "seed " + seed + ": the subset snapshot plans as the whole stock");
            compared++;
        }
        System.out.println("  subset snapshot: " + compared + " plans equal to the whole stock's");
    }

    private static boolean same(BigPlan a, BigPlan b) {
        return a.flags() == b.flags() && a.amount().equals(b.amount()) && a.bytes().equals(b.bytes())
                && a.items().crafts().equals(b.items().crafts())
                && a.items().used().entries().equals(b.items().used().entries())
                && a.items().missing().entries().equals(b.items().missing().entries());
    }

    /** A subset snapshot taken under an older generation is not planned on: the caller snapshots again. */
    private static void stale() {
        BigWorld world = new BigWorld();
        AEKey top = key("stop");
        add(world, "stop", out(top, 1), in(key("sleaf"), 1));
        AtomicLong generation = new AtomicLong();
        ICraftingService service = withGeneration(world, generation);
        plan(service, BigStock.of(world.stock), top, BigInteger.ONE, false);
        BigStock subset = BigStock.snapshot(service, world.stock, top, false);
        generation.incrementAndGet();
        check(plan(service, subset, top, BigInteger.ONE, false).is(BigPlan.STALE),
                "a subset snapshot of an older generation is marked stale");
        System.out.println("  stale subset snapshots are marked for a new snapshot");
    }

    /** {@code world}'s crafting service with a provider generation read from {@code generation}. */
    static ICraftingService withGeneration(BigWorld world, AtomicLong generation) {
        Object proxy = Proxy.newProxyInstance(GraphPlannerCases.class.getClassLoader(),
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
}
