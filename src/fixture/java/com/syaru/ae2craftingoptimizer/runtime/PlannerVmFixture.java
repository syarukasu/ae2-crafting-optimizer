package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.PlannerStats;
import java.math.BigInteger;
import java.util.Random;

/**
 * The v3 planner engines (compiled DAG VM, subtree VM, galloping branches) against the tree planner
 * (engines off), field by field: random DAG networks first, then the cases of each engine.
 */
public final class PlannerVmFixture {
    private PlannerVmFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        PlannerVmCases.run();
        PlannerVmBranchCases.run();
        PlannerVmCacheCases.run();
        randomNetworks();
        System.out.println("planner engines fixture passed");
    }

    private static void randomNetworks() {
        String seeds = System.getProperty("aco.vmSeed", "1:3000");
        int first = Integer.parseInt(seeds.split(":")[0]);
        int last = Integer.parseInt(seeds.contains(":") ? seeds.split(":")[1] : seeds);
        int compared = 0;
        int skipped = 0;
        PlannerStats.reset();
        for (int seed = first; seed <= last; seed++) {
            Random random = new Random(seed);
            VmNetworks.Generated network = VmNetworks.generate(random);
            AEKey what = network.keys().get(random.nextInt(Math.min(3, network.keys().size())));
            BigInteger amount = amount(random);
            boolean craftLess = random.nextInt(4) == 0;
            long start = System.nanoTime();
            BigPlan reference = VmNetworks.plan(network.world(), what, amount, craftLess, 0);
            long middle = System.nanoTime();
            long used = engineUses();
            BigPlan engines = VmNetworks.plan(network.world(), what, amount, craftLess, BigCalculation.ALL_ENGINES);
            boolean treeOnly = engineUses() == used;
            long end = System.nanoTime();
            if (Boolean.getBoolean("aco.vmTimes") && end - start > 200_000_000L) {
                System.out.println("  seed " + seed + ": tree " + (middle - start) / 1_000_000 + " ms, engines "
                        + (end - middle) / 1_000_000 + " ms");
            }
            if (reference == null || reference.is(BigPlan.TOO_COMPLEX)) {
                skipped++;
                continue;
            }
            check(engines != null, "seed " + seed + ": the engines threw");
            String difference = VmNetworks.difference(reference, engines);
            check(difference == null, "seed " + seed + " (" + amount + (craftLess ? ", craft less" : "") + "): "
                    + difference);
            String bytes = treeOnly ? VmNetworks.bytesDifference(reference, engines) : null;
            check(bytes == null, "seed " + seed + ": planned by the tree alone, yet " + bytes);
            compared++;
        }
        System.out.println("  random DAG networks: " + compared + " plans equal to the tree planner (" + skipped
                + " skipped; " + PlannerStats.PLANS.sum() + " whole plans and " + PlannerStats.SUBTREES.sum()
                + " subtree requests on the VM, " + PlannerStats.BATCHES.sum() + " galloping batches)");
    }

    private static long engineUses() {
        return PlannerStats.PLANS.sum() + PlannerStats.SUBTREES.sum() + PlannerStats.BATCHES.sum();
    }

    private static BigInteger amount(Random random) {
        return switch (random.nextInt(10)) {
            case 0 -> BigInteger.valueOf(1 + random.nextInt(1_000_000));
            case 1 -> BigInteger.TEN.pow(15 + random.nextInt(40)).add(BigInteger.valueOf(random.nextInt(1000)));
            case 2, 3 -> BigInteger.valueOf(1 + random.nextInt(3));
            default -> BigInteger.valueOf(1 + random.nextInt(200));
        };
    }
}
