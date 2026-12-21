package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Review item 1: a calculation never asks its grid's patterns or crafting service from the planner thread, as AE2's own
 * calculation asks them only while the server thread waits for it. On the random networks of {@link BigPlannerFixture}
 * (substitutes, variants, container items, emitters, several patterns per item, cycles), a calculation made on this
 * thread and run on another thread, which may ask nothing ({@link BigWorld#forbidden}), runs again after each question
 * this thread answers ({@link BigCalculation#retry}, as {@code UnifiedPlanner} does) and ends with the plan the same
 * calculation makes run on this thread, field by field and in AE2's order of crafts.
 */
public final class PlanWorldFixture {
    private static final long BUDGET = 400_000;
    private static final int ROUNDS = 256;

    private PlanWorldFixture() {
    }

    public static void main(String[] args) throws InterruptedException, ExecutionException {
        FixtureSupport.markBootstrapped();
        ExecutorService planner = Executors.newSingleThreadExecutor();
        int compared = 0;
        int retried = 0;
        try {
            for (int seed = 1; seed <= 2000; seed++) {
                Random random = new Random(seed);
                BigPlannerFixture.Generated network = BigPlannerFixture.generate(random);
                AEKey what = network.items().get(random.nextInt(Math.min(3, network.items().size())));
                BigInteger amount = BigInteger.valueOf(1 + random.nextInt(random.nextBoolean() ? 9 : 120));
                boolean craftLess = random.nextBoolean();
                BigPlan here;
                try {
                    here = calculation(network.world(), what).run(amount, craftLess, BUDGET);
                } catch (RuntimeException failed) {
                    continue;
                }
                int[] rounds = new int[1];
                BigPlan there = elsewhere(planner, calculation(network.world(), what), amount, craftLess, rounds);
                same(here, there, "seed " + seed);
                retried += rounds[0] > 0 ? 1 : 0;
                compared++;
            }
        } finally {
            planner.shutdownNow();
        }
        FixtureSupport.check(compared > 1500, "the random networks were planned: " + compared);
        System.out.println("Plan world fixture passed (" + compared + " plans made on a planner thread that asks"
                + " nothing equal to the same plans made on the server thread; " + retried
                + " needed questions answered between runs)");
    }

    private static BigCalculation calculation(BigWorld world, AEKey what) {
        return new BigCalculation(world.service, null, BigStock.of(world.stock), what);
    }

    /** Runs on the planner thread, answering here what it could not ask, until a plan ends without a question. */
    private static BigPlan elsewhere(ExecutorService planner, BigCalculation first, BigInteger amount,
            boolean craftLess, int[] rounds) throws InterruptedException, ExecutionException {
        BigCalculation calculation = first;
        while (true) {
            BigCalculation current = calculation;
            BigPlan plan = planner.submit(() -> {
                BigWorld.forbidden = Thread.currentThread();
                try {
                    return current.run(amount, craftLess, BUDGET);
                } finally {
                    BigWorld.forbidden = null;
                }
            }).get();
            if (!current.missed()) {
                return plan;
            }
            FixtureSupport.check(plan.is(BigPlan.STALE), "a run that met a question ends as stale");
            FixtureSupport.check(++rounds[0] < ROUNDS, "the questions run out");
            calculation = current.retry();
        }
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
