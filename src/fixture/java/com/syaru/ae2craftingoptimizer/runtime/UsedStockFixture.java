package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.PlanFutureProbe;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The stock check before a normal order's plan is built (3.0.3, the ".432" extraction failure): the network is asked,
 * per key the plan takes from it and only those ({@code SIMULATE}), what it gives the requester. A fluid the cached
 * inventory lists at 432 mB that a storage gives none (or part) of is capped, and the order planned again crafts the
 * rest or reports it missing, so the job never starts on stock it cannot extract. Nothing is asked without an action
 * source or where AE2 already planned on simulated extraction.
 */
public final class UsedStockFixture {
    private UsedStockFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        BigWorld world = new BigWorld();
        AEKey root = new BigWorld.Key("cell", BigWorld.ITEMS, null, 1, 0);
        AEKey fluid = new BigWorld.Key("acid", BigWorld.FLUIDS, null, 2, 0);
        AEKey ore = new BigWorld.Key("ore", BigWorld.ITEMS, null, 3, 0);
        AEKey other = new BigWorld.Key("frame", BigWorld.ITEMS, null, 4, 0);
        world.add(new BigWorld.Pattern("cell", new GenericStack[] {new GenericStack(root, 1)}, new BigWorld.Input[] {
            input(fluid, 432), input(other, 1)}));
        world.add(new BigWorld.Pattern("acid", new GenericStack[] {new GenericStack(fluid, 144)},
                new BigWorld.Input[] {input(ore, 1)}));
        world.stock.add(fluid, 432);
        world.stock.add(ore, 10);
        world.stock.add(other, 5);
        BigPlan first = plan(world, null);
        check(first.items().used().get(fluid).longValueExact() == 432 && crafts(first) == 0,
                "the cached 432 mB is planned on: " + first.items().used().entries());
        nothingGiven(world, first, fluid);
        partlyGiven(world, first, fluid);
        notAsked(first);
        System.out.println("Used stock fixture passed (a key the network gives none or part of is capped and planned "
                + "again: crafted instead; only the used keys asked; nothing asked without a source or with simulated "
                + "extraction)");
    }

    private static BigWorld.Input input(AEKey key, long amount) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, amount)}, 1, null, false);
    }

    private static BigPlan plan(BigWorld world, Object2LongMap<AEKey> caps) {
        BigStock stock = BigStock.of(world.stock);
        if (caps != null) {
            PlanFutureProbe.cap(stock, caps);
        }
        AEKey root = world.patterns.keySet().iterator().next();
        return new BigCalculation(world.service, null, stock, root).run(BigInteger.ONE, false, 1_000_000);
    }

    private static long crafts(BigPlan plan) {
        long total = 0;
        for (BigInteger crafts : plan.items().crafts().values()) {
            total += crafts.longValueExact();
        }
        return total - 1;
    }

    /** A storage that gives {@code given} per key (the whole ask for keys not listed); counts the keys asked. */
    private static MEStorage storage(Map<AEKey, Long> given, AtomicInteger asked) {
        return BigWorld.proxy(MEStorage.class, (method, args) -> {
            check("extract".equals(method.getName()), "only extract is asked: " + method.getName());
            check(args[2] == Actionable.SIMULATE, "the check only simulates");
            asked.incrementAndGet();
            long wanted = (Long) args[1];
            return Math.min(wanted, given.getOrDefault((AEKey) args[0], wanted));
        });
    }

    private static IActionSource source() {
        return BigWorld.proxy(IActionSource.class, (m, a) -> java.util.Optional.empty());
    }

    /** The storage gives none of the fluid: capped at 0, planned again, the 432 mB crafted from ore. */
    private static void nothingGiven(BigWorld world, BigPlan first, AEKey fluid) {
        AtomicInteger asked = new AtomicInteger();
        Map<AEKey, Long> given = new HashMap<>();
        given.put(fluid, 0L);
        Object2LongMap<AEKey> caps = PlanFutureProbe.shortfalls(storage(given, asked), source(), first.items().used(),
                false);
        check(caps.size() == 1 && caps.getLong(fluid) == 0, "the fluid is short, capped at 0: " + caps);
        check(asked.get() == first.items().used().entries().size(), "only the plan's used keys are asked: "
                + asked.get());
        BigPlan again = plan(world, caps);
        check(again.items().used().get(fluid).signum() == 0 && crafts(again) == 3 && !again.is(BigPlan.SIMULATION),
                "planned again, the fluid crafted (3 crafts of 144 mB): " + again.items().crafts());
    }

    /** The storage gives 100 of 432 mB: capped at 100, the rest crafted. */
    private static void partlyGiven(BigWorld world, BigPlan first, AEKey fluid) {
        Map<AEKey, Long> given = new HashMap<>();
        given.put(fluid, 100L);
        Object2LongMap<AEKey> caps = PlanFutureProbe.shortfalls(storage(given, new AtomicInteger()), source(),
                first.items().used(), false);
        check(caps.getLong(fluid) == 100, "capped at what the storage gives: " + caps);
        BigPlan again = plan(world, caps);
        check(again.items().used().get(fluid).longValueExact() <= 100 && crafts(again) >= 3, "the rest crafted: "
                + again.items().used().entries() + " " + again.items().crafts());
    }

    /** No action source, or AE2 already planned on simulated extraction: the storage is not asked. */
    private static void notAsked(BigPlan first) {
        AtomicInteger asked = new AtomicInteger();
        MEStorage storage = storage(new HashMap<>(), asked);
        BigCounter used = first.items().used();
        check(PlanFutureProbe.shortfalls(storage, null, used, false).isEmpty() && asked.get() == 0,
                "no source: nothing asked");
        check(PlanFutureProbe.shortfalls(storage, source(), used, true).isEmpty() && asked.get() == 0,
                "simulated extraction: nothing asked");
        check(PlanFutureProbe.shortfalls(storage, source(), used, false).isEmpty() && asked.get() > 0,
                "a storage that gives all: no shortfall");
    }
}
