package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.in;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.item;
import static com.syaru.ae2craftingoptimizer.runtime.VmCaseSupport.pattern;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import java.math.BigInteger;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/** Case 10: the DAG cache by provider generation and the O(V) subset snapshot. */
final class PlannerVmCacheCases {
    private PlannerVmCacheCases() {
    }

    static void run() {
        generation();
        subsets();
        stale();
    }

    /** A compiled DAG is reused while the generation stands, and dropped when it changes. */
    private static void generation() {
        BigWorld world = new BigWorld();
        AEKey top = item("top");
        AEKey mid = item("mid");
        IPatternDetails first = pattern("top v1", top, 1, in(mid, 2));
        world.patterns.put(top, List.of(first));
        world.add(pattern("mid", mid, 1, in(item("leaf"), 1)));
        AtomicLong generation = new AtomicLong();
        ICraftingService service = VmCaseSupport.withGeneration(world, generation);
        BigInteger order = BigInteger.TEN;
        BigPlan before = VmCaseSupport.plan(service, BigStock.of(world.stock), top, order, false,
                BigCalculation.ALL_ENGINES);
        IPatternDetails second = pattern("top v2", top, 1, in(mid, 5));
        world.patterns.put(top, List.of(second));
        BigPlan cached = VmCaseSupport.plan(service, BigStock.of(world.stock), top, order, false,
                BigCalculation.ALL_ENGINES);
        check(before.items().crafts().containsKey(first) && cached.items().crafts().containsKey(first),
                "the compiled DAG is reused while the provider generation stands");
        generation.incrementAndGet();
        BigPlan after = VmCaseSupport.plan(service, BigStock.of(world.stock), top, order, false,
                BigCalculation.ALL_ENGINES);
        check(after.items().crafts().containsKey(second) && !after.items().crafts().containsKey(first),
                "a new provider generation drops the old DAGs");
        System.out.println("  10. cache: reused within a generation, dropped on the next");
    }

    /** On random networks, a plan on the subset snapshot equals the plan on the whole stock. */
    private static void subsets() {
        int compared = 0;
        int subsets = 0;
        for (int seed = 1; seed <= 1500; seed++) {
            Random random = new Random(seed);
            VmNetworks.Generated network = VmNetworks.generate(random);
            AEKey what = network.keys().get(random.nextInt(Math.min(3, network.keys().size())));
            BigInteger amount = BigInteger.valueOf(1 + random.nextInt(200));
            ICraftingService service = VmCaseSupport.withGeneration(network.world(), new AtomicLong());
            long onVm = VmCaseSupport.wholePlans(() -> VmCaseSupport.plan(service, BigStock.of(network.world().stock),
                    what, amount, false, BigCalculation.ALL_ENGINES));
            BigStock subset = BigStock.snapshot(service, network.world().stock, what, false);
            for (int engines : new int[] {BigCalculation.ALL_ENGINES, 0}) {
                BigPlan reference = VmCaseSupport.plan(service, BigStock.of(network.world().stock), what, amount,
                        false, engines);
                BigPlan onSubset = VmCaseSupport.plan(service, subset, what, amount, false, engines);
                check(VmNetworks.difference(reference, onSubset) == null, "seed " + seed + ": subset snapshot "
                        + VmNetworks.difference(reference, onSubset));
            }
            subsets += (int) onVm;
            compared++;
        }
        System.out.println("  10. subset snapshot: " + compared + " plans equal to the whole stock's (" + subsets
                + " of them on a cached DAG's subset)");
    }

    /** A subset snapshot taken under an older generation is not planned on: the caller snapshots again. */
    private static void stale() {
        BigWorld world = new BigWorld();
        AEKey top = item("top");
        world.add(pattern("top", top, 1, in(item("leaf"), 1)));
        AtomicLong generation = new AtomicLong();
        ICraftingService service = VmCaseSupport.withGeneration(world, generation);
        VmCaseSupport.plan(service, BigStock.of(world.stock), top, BigInteger.ONE, false, BigCalculation.ALL_ENGINES);
        BigStock subset = BigStock.snapshot(service, world.stock, top, false);
        generation.incrementAndGet();
        BigPlan plan = VmCaseSupport.plan(service, subset, top, BigInteger.ONE, false, BigCalculation.ALL_ENGINES);
        check(plan.is(BigPlan.STALE), "a subset snapshot of an older generation is marked stale");
        System.out.println("  10. stale subset snapshots are marked for a new snapshot");
    }
}
