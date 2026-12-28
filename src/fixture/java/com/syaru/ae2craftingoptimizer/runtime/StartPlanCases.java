package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.plan.PlanFutureProbe;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;

/**
 * A plan that starts after the stock moved: while the network gives all it takes it starts as it is; where another order
 * took some, the same output and amount are planned on what is left, on what the network really gives where it shows more;
 * where they can no longer be made whole, the plan goes on as it was, for AE2 to name what is missing.
 */
final class StartPlanCases {
    private static final long AMOUNT = 3;
    private final BigWorld world = new BigWorld();
    private final AEKey plate = new BigWorld.Key("plate", BigWorld.ITEMS, null, 1, 0);
    private final AEKey ingot = new BigWorld.Key("ingot", BigWorld.ITEMS, null, 2, 0);
    private final AEKey ore = new BigWorld.Key("ore", BigWorld.ITEMS, null, 3, 0);
    /** What the network shows of the ore and never gives. */
    private long phantom;
    private int planned;
    /** How long a planning takes, in milliseconds. */
    private long takes;

    private StartPlanCases() {
        world.add(pattern("plate", plate, ingot, 2));
        world.add(pattern("ingot", ingot, ore, 1));
        world.stock.add(ingot, 6);
        world.stock.add(ore, 10);
    }

    static void run() {
        new StartPlanCases().untouched();
        new StartPlanCases().moved();
        new StartPlanCases().gone();
        new StartPlanCases().shownNotGiven();
        new StartPlanCases().inTime();
        budget();
        System.out.println("  starts: a plan whose stock moved is planned again for the same output, else left to AE2");
    }

    private void untouched() {
        ICraftingPlan plan = first();
        check(start(plan) == plan && planned == 0, "nothing moved: the plan starts as it is, not planned again");
    }

    private void moved() {
        ICraftingPlan plan = first();
        world.stock.remove(ingot, 2);
        ICraftingPlan now = start(plan);
        check(now != plan && planned == 1 && now.finalOutput().equals(plan.finalOutput()) && !now.simulation(),
                "two ingots went: the same order is planned again, once: " + planned);
        check(now.usedItems().get(ingot) == 4 && now.usedItems().get(ore) == 2, "on the four left, two made of ore: "
                + now.usedItems().get(ingot) + " and " + now.usedItems().get(ore));
    }

    private void gone() {
        ICraftingPlan plan = first();
        world.stock.remove(ingot, 6);
        world.stock.remove(ore, 9);
        check(start(plan) == plan, "it can no longer be made whole: the plan goes on as it was");
    }

    /** The ore the network shows but does not give is found at the second look; the order then cannot be made whole. */
    private void shownNotGiven() {
        ICraftingPlan plan = first();
        world.stock.remove(ingot, 2);
        phantom = 9;
        check(start(plan) == plan && planned == 2, "ore shown and not given is not counted twice: " + planned);
    }

    /** No planning begins once the time is up: the plan goes on as it was (issue 340). */
    private void inTime() {
        ICraftingPlan plan = first();
        world.stock.remove(ingot, 2);
        check(start(plan, 0L) == plan && planned == 0, "no time left: not planned again");
        phantom = 9;
        takes = 30L;
        check(start(plan, 10_000_000L) == plan && planned == 1, "the second planning does not begin: " + planned);
        phantom = 0;
        planned = 0;
        check(start(plan, 60_000_000_000L) != plan && planned == 1, "in time it is planned again");
    }

    /** The starts of a tick share their time, the next tick's have it anew. */
    private static void budget() {
        long[] left = PlanFutureProbe.budget(500L, new long[][] {{7, 200}, {7, 200}, {7, 400}, {8, 100}, {7, 0}});
        check(java.util.Arrays.equals(left, new long[] {300, 100, 0, 400, 500}), java.util.Arrays.toString(left));
    }

    private ICraftingPlan first() {
        BigPlan plan = calculate(null);
        ICraftingPlan built = world.built(plate, AMOUNT, false, plan);
        check(built.usedItems().get(ingot) == 6 && !built.simulation(), "the plan takes every ingot");
        return built;
    }

    private BigPlan calculate(Object2LongMap<AEKey> caps) {
        BigStock stock = BigStock.of(world.stock);
        if (caps != null) {
            PlanFutureProbe.cap(stock, caps);
        }
        return new BigCalculation(world.service, null, stock, plate).run(BigInteger.valueOf(AMOUNT), false);
    }

    private ICraftingPlan start(ICraftingPlan plan) {
        return start(plan, Long.MAX_VALUE);
    }

    private ICraftingPlan start(ICraftingPlan plan, long nanos) {
        return PlanFutureProbe.starts(plan, new PlanFutureProbe.Start() {
            @Override
            public long gives(AEKey key, long amount) {
                long held = world.stock.get(key) - (key == ore ? phantom : 0L);
                return Math.min(held, amount);
            }

            @Override
            public BigPlan plan(GenericStack output, Object2LongMap<AEKey> caps) {
                planned++;
                java.util.concurrent.locks.LockSupport.parkNanos(takes * 1_000_000L);
                check(output.what() == plate && output.amount() == AMOUNT, "the order that was confirmed: " + output);
                return calculate(caps);
            }

            @Override
            public ICraftingPlan build(BigPlan again) {
                return world.built(plate, AMOUNT, false, again);
            }
        }, nanos);
    }

    private static BigWorld.Pattern pattern(String name, AEKey output, AEKey input, long count) {
        return new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(output, 1)}, new BigWorld.Input[] {
            new BigWorld.Input(new GenericStack[] {new GenericStack(input, 1)}, count, null, false)});
    }
}
