package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.RuntimeHost;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Review item 1: a calculation never asks its grid's patterns or crafting service from the planner thread, as AE2's own
 * calculation asks them only while the server thread waits for it. On the random networks of {@link BigPlannerFixture}
 * (substitutes, variants, container items, emitters, several patterns per item, cycles), a calculation made on this
 * thread and run on another thread, which may ask nothing ({@link BigWorld#FORBIDDEN}), runs again after each question
 * this thread answers ({@link BigCalculation#retry}, as {@code UnifiedPlanner} does) and ends with the plan the same
 * calculation makes run on this thread, field by field and in AE2's order of crafts.
 *
 * <p>Review 8.2: the same with a crafting service that has a provider generation, as the crafting service mixin gives
 * AE2's, so the calculations share that generation's answers ({@code PlanAnswers}, its walked roots included): a second
 * calculation of a root reads the answers the first one asked and needs no question, and calculations of several
 * roots run at once on four planner threads over the one shared set of answers, the server thread answering what any
 * of them could not ask. A seed whose calculation throws on this thread is not skipped: the planner thread must throw
 * the same, and such seeds are counted and bounded.</p>
 */
public final class PlanWorldFixture {
    private static final long BUDGET = 400_000;
    private static final int ROUNDS = 256;
    private static final int SEEDS = 2000;
    private static final int SHARED_SEEDS = 400;
    private static final int PARALLEL = 4;

    private PlanWorldFixture() {
    }

    public static void main(String[] args) throws InterruptedException, ExecutionException {
        FixtureSupport.markBootstrapped();
        ExecutorService planner = Executors.newSingleThreadExecutor();
        ExecutorService planners = Executors.newFixedThreadPool(PARALLEL);
        int[] counts = new int[5];
        try {
            for (int seed = 1; seed <= SEEDS; seed++) {
                plainSeed(planner, seed, counts);
            }
            for (int seed = 1; seed <= SHARED_SEEDS; seed++) {
                sharedSeed(planner, planners, seed, counts);
            }
        } finally {
            planner.shutdownNow();
            planners.shutdownNow();
        }
        FixtureSupport.check(counts[0] > 1500, "the random networks were planned: " + counts[0]);
        FixtureSupport.check(counts[2] <= SEEDS / 4, "seeds whose calculation throws stay few: " + counts[2]);
        FixtureSupport.check(counts[3] > SHARED_SEEDS / 2, "shared-generation seeds compared: " + counts[3]);
        System.out.println("Plan world fixture passed (" + counts[0] + " plans made on a planner thread that asks"
                + " nothing equal to the same plans made on the server thread; " + counts[1]
                + " needed questions answered between runs; " + counts[2] + " seeds whose calculation throws, thrown"
                + " the same on the planner thread; " + counts[3] + " seeds on a shared provider generation: a second"
                + " calculation of each root asked nothing, " + counts[4] + " calculations run " + PARALLEL
                + " at a time over the shared answers, equal to the server thread's)");
    }

    /** One random network on a crafting service without a generation (answers of its own for each calculation). */
    private static void plainSeed(ExecutorService planner, int seed, int[] counts)
            throws InterruptedException, ExecutionException {
        Random random = new Random(seed);
        BigPlannerFixture.Generated network = BigPlannerFixture.generate(random);
        AEKey what = network.items().get(random.nextInt(Math.min(3, network.items().size())));
        BigInteger amount = BigInteger.valueOf(1 + random.nextInt(random.nextBoolean() ? 9 : 120));
        boolean craftLess = random.nextBoolean();
        BigPlan here;
        try {
            here = calculation(network.world().service, network.world(), what).run(amount, craftLess, BUDGET);
        } catch (RuntimeException failed) {
            thrownAlike(planner, calculation(network.world().service, network.world(), what), amount, craftLess,
                    failed, "seed " + seed);
            counts[2]++;
            return;
        }
        int[] rounds = new int[1];
        BigPlan there = elsewhere(planner, calculation(network.world().service, network.world(), what), amount,
                craftLess, rounds);
        same(here, there, "seed " + seed);
        counts[1] += rounds[0] > 0 ? 1 : 0;
        counts[0]++;
    }

    /**
     * One random network on a crafting service with a provider generation: a root planned on the planner thread, then
     * again from the shared answers with no question, then up to three roots at once on the planner threads.
     */
    private static void sharedSeed(ExecutorService planner, ExecutorService planners, int seed, int[] counts)
            throws InterruptedException, ExecutionException {
        Random random = new Random(seed * 7919L);
        BigPlannerFixture.Generated network = BigPlannerFixture.generate(random);
        ICraftingService shared = generational(network.world().service, seed);
        List<AEKey> roots = network.items().subList(0, Math.min(3, network.items().size()));
        BigInteger amount = BigInteger.valueOf(1 + random.nextInt(60));
        boolean craftLess = random.nextBoolean();
        List<BigPlan> expected = new ArrayList<>();
        for (AEKey root : roots) {
            try {
                expected.add(calculation(network.world().service, network.world(), root).run(amount, craftLess, BUDGET));
            } catch (RuntimeException failed) {
                return;
            }
        }
        int[] rounds = new int[1];
        same(expected.get(0), elsewhere(planner, calculation(shared, network.world(), roots.get(0)), amount, craftLess,
                rounds), "shared seed " + seed);
        rounds[0] = 0;
        same(expected.get(0), elsewhere(planner, calculation(shared, network.world(), roots.get(0)), amount, craftLess,
                rounds), "shared seed " + seed + ", again");
        FixtureSupport.check(rounds[0] == 0, "the generation's walked answers serve a second calculation without a "
                + "question: seed " + seed + ", " + rounds[0] + " rounds");
        List<BigPlan> parallel = atOnce(planners, shared, network.world(), roots, amount, craftLess);
        for (int i = 0; i < roots.size(); i++) {
            same(expected.get(i), parallel.get(i), "shared seed " + seed + ", root " + i + " at once");
        }
        counts[3]++;
        counts[4] += roots.size();
    }

    /**
     * Calculations of {@code roots} made on this thread over the shared answers and run at once on the planner threads;
     * whichever ends on a question is answered here and run again, until every one ends without one.
     */
    private static List<BigPlan> atOnce(ExecutorService planners, ICraftingService service, BigWorld world,
            List<AEKey> roots, BigInteger amount, boolean craftLess) throws InterruptedException, ExecutionException {
        List<BigCalculation> calculations = new ArrayList<>();
        for (AEKey root : roots) {
            calculations.add(calculation(service, world, root));
        }
        List<BigPlan> plans = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            List<Future<BigPlan>> running = new ArrayList<>();
            for (BigCalculation current : calculations) {
                running.add(planners.submit(() -> planned(current, amount, craftLess)));
            }
            plans.clear();
            boolean missed = false;
            for (int i = 0; i < running.size(); i++) {
                plans.add(running.get(i).get());
                if (calculations.get(i).missed()) {
                    calculations.set(i, calculations.get(i).retry());
                    missed = true;
                }
            }
            if (!missed) {
                return plans;
            }
        }
        throw new AssertionError("the questions run out");
    }

    /**
     * {@code service} as AE2's crafting service with the crafting service mixin: its provider generation (here fixed)
     * lets every calculation on it share one set of answers, asked on this thread only.
     */
    private static ICraftingService generational(ICraftingService service, long generation) {
        return (ICraftingService) Proxy.newProxyInstance(PlanWorldFixture.class.getClassLoader(),
                new Class<?>[] {ICraftingService.class, RuntimeHost.class}, (self, method, args) -> {
                    switch (method.getName()) {
                        case "aco$providerGeneration":
                            return generation;
                        case "aco$runtime":
                            return null;
                        case "hashCode":
                            return System.identityHashCode(self);
                        case "equals":
                            return self == args[0];
                        default:
                            try {
                                return method.invoke(service, args);
                            } catch (InvocationTargetException thrown) {
                                throw thrown.getCause();
                            }
                    }
                });
    }

    private static BigCalculation calculation(ICraftingService service, BigWorld world, AEKey what) {
        return new BigCalculation(service, null, BigStock.of(world.stock), what);
    }

    /** One run on the calling thread as a planner thread, which may ask nothing. */
    private static BigPlan planned(BigCalculation calculation, BigInteger amount, boolean craftLess) {
        BigWorld.FORBIDDEN.add(Thread.currentThread());
        try {
            return calculation.run(amount, craftLess, BUDGET);
        } finally {
            BigWorld.FORBIDDEN.remove(Thread.currentThread());
        }
    }

    /** Runs on the planner thread, answering here what it could not ask, until a plan ends without a question. */
    private static BigPlan elsewhere(ExecutorService planner, BigCalculation first, BigInteger amount,
            boolean craftLess, int[] rounds) throws InterruptedException, ExecutionException {
        BigCalculation calculation = first;
        while (true) {
            BigCalculation current = calculation;
            BigPlan plan = planner.submit(() -> planned(current, amount, craftLess)).get();
            if (!current.missed()) {
                return plan;
            }
            FixtureSupport.check(plan.is(BigPlan.STALE), "a run that met a question ends as stale");
            FixtureSupport.check(++rounds[0] < ROUNDS, "the questions run out");
            calculation = current.retry();
        }
    }

    /** A calculation that threw on this thread throws the same on the planner thread, after its questions. */
    private static void thrownAlike(ExecutorService planner, BigCalculation first, BigInteger amount, boolean craftLess,
            RuntimeException here, String label) throws InterruptedException {
        try {
            elsewhere(planner, first, amount, craftLess, new int[1]);
        } catch (ExecutionException thrown) {
            FixtureSupport.check(thrown.getCause() != null && thrown.getCause().getClass() == here.getClass(),
                    label + ": the planner thread throws as the server thread: " + thrown.getCause() + " vs " + here);
            return;
        }
        throw new AssertionError(label + ": the server thread threw " + here + ", the planner thread did not");
    }

    private static void same(BigPlan here, BigPlan there, String label) {
        FixtureSupport.check(here.flags() == there.flags() && here.bytes().equals(there.bytes())
                && here.ae2Bytes() == there.ae2Bytes() && here.amount().equals(there.amount()),
                label + ": same flags, bytes and amount " + here + " vs " + there);
        if (!here.known()) {
            return;
        }
        FixtureSupport.check(map(here.items().used()).equals(map(there.items().used())), label + ": same items used");
        FixtureSupport.check(map(here.items().emitted()).equals(map(there.items().emitted())), label + ": same emitted");
        FixtureSupport.check(map(here.items().missing()).equals(map(there.items().missing())), label + ": same missing");
        FixtureSupport.check(crafts(here).equals(crafts(there)), label + ": same crafts in the same order");
    }

    private static Map<AEKey, BigInteger> map(BigCounter counter) {
        Map<AEKey, BigInteger> out = new HashMap<>();
        for (var entry : counter.entries()) {
            out.put(entry.getKey(), entry.getValue());
        }
        return out;
    }

    private static List<String> crafts(BigPlan plan) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<IPatternDetails, BigInteger> craft : plan.items().crafts().entrySet()) {
            out.add(craft.getKey() + " x" + craft.getValue());
        }
        return out;
    }
}
