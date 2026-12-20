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
import java.util.Random;

/**
 * A normal order ({@code beginCraftingCalculation}, up to {@link Integer#MAX_VALUE}) planned on the DAG VM and built as
 * AE2's plan ({@link VmPlans}, through AE2's own {@code buildCraftingPlan} on a calculation AE2's constructor makes,
 * which reads the plan's own flags) against AE2's own {@code CraftingCalculation} run on the same network, with either
 * of AE2's strategies (one order in four crafts less): the output, the simulation and multiple path flags, every used,
 * emitted, missing and crafted amount equal AE2's, on random networks (several paths, surplus of multi-output
 * patterns, shortfalls that make a simulation or a smaller amount, substitutes, container items, emitters, cycles) and
 * on a deep diamond DAG whose tree AE2 walks path by path. The plan's bytes are the VM's count of AE2's bytes
 * ({@link BigPlan#ae2Bytes}). A plan the VM marks too complex or not long-safe is left to AE2's own calculation and so
 * is not compared.
 */
public final class NormalOrderFixture {
    private static final long BUDGET = 400_000;
    private static final int DEPTH = 14;

    private NormalOrderFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        randomOrdersEqualAe2();
        deepDiamondEqualsAe2();
        System.out.println("Normal order fixture passed");
    }

    private static void randomOrdersEqualAe2() throws ReflectiveOperationException {
        int compared = 0;
        int simulated = 0;
        int multi = 0;
        int leftToAe2 = 0;
        int lessCompared = 0;
        int reduced = 0;
        for (int seed = 1; seed <= 3000; seed++) {
            Random random = new Random(seed);
            BigPlannerFixture.Generated network = BigPlannerFixture.generate(random);
            AEKey what = network.items().get(random.nextInt(Math.min(3, network.items().size())));
            long amount = 1 + random.nextInt(random.nextBoolean() ? 9 : 120);
            boolean craftLess = seed % 4 == 0;
            BigPlan vm = vm(network.world(), what, amount, craftLess);
            if (vm == null || vm.is(BigPlan.TOO_COMPLEX) || !vm.is(BigPlan.LONG_SAFE)) {
                leftToAe2++;
                continue;
            }
            ICraftingPlan ae2 = network.world().ae2(what, amount, craftLess);
            CraftingPlan ours = network.world().built(what, amount, craftLess, vm);
            same(ae2, ours, vm, "seed " + seed + (craftLess ? " (craft less)" : ""));
            compared++;
            lessCompared += craftLess ? 1 : 0;
            reduced += craftLess && ae2.finalOutput().amount() < amount ? 1 : 0;
            simulated += ae2.simulation() ? 1 : 0;
            multi += ae2.multiplePaths() ? 1 : 0;
        }
        check(compared > 2000 && simulated > 200 && multi > 200 && lessCompared > 400 && reduced > 0,
                "the random orders cover the planner: " + compared + " compared, " + simulated + " simulated, " + multi
                + " with several paths, " + lessCompared + " crafting less (" + reduced + " reduced)");
        System.out.println("  random orders: " + compared + " plans equal to AE2 (" + simulated + " simulated, " + multi
                + " with several paths, " + lessCompared + " crafting less of which " + reduced + " reduced, "
                + leftToAe2 + " left to AE2's calculation)");
    }

    private static BigPlan vm(BigWorld world, AEKey what, long amount, boolean craftLess) {
        try {
            return new BigCalculation(world.service, null, BigStock.of(world.stock), what)
                    .run(BigInteger.valueOf(amount), craftLess, BUDGET);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * X(i) is made of A(i) and B(i), each made of one X(i + 1): AE2's tree has 2^DEPTH paths to the last level, the
     * VM's DAG one node per key. Both plans are equal; the times are printed.
     */
    private static void deepDiamondEqualsAe2() throws ReflectiveOperationException {
        BigWorld world = new BigWorld();
        AEKey[] levels = new AEKey[DEPTH + 1];
        for (int i = 0; i <= DEPTH; i++) {
            levels[i] = new BigWorld.Key("x" + i, BigWorld.ITEMS, null, i, 0);
        }
        for (int i = 0; i < DEPTH; i++) {
            AEKey left = new BigWorld.Key("a" + i, BigWorld.ITEMS, null, 100 + i, 0);
            AEKey right = new BigWorld.Key("b" + i, BigWorld.ITEMS, null, 200 + i, 0);
            world.add(pattern("x" + i, levels[i], one(left), one(right)));
            world.add(pattern("a" + i, left, one(levels[i + 1])));
            world.add(pattern("b" + i, right, one(levels[i + 1])));
        }
        long amount = 3;
        world.stock.add(levels[DEPTH], amount << DEPTH);
        long started = System.nanoTime();
        BigPlan vm = vm(world, levels[0], amount, false);
        long vmNanos = System.nanoTime() - started;
        check(vm != null && vm.is(BigPlan.LONG_SAFE) && !vm.is(BigPlan.SIMULATION), "the diamond plans on the VM");
        started = System.nanoTime();
        ICraftingPlan ae2 = world.ae2(levels[0], amount, false);
        long ae2Nanos = System.nanoTime() - started;
        same(ae2, world.built(levels[0], amount, false, vm), vm, "diamond");
        System.out.println("  deep diamond (" + DEPTH + " levels, " + (1L << DEPTH) + " tree paths): VM "
                + vmNanos / 1_000_000 + " ms, AE2 " + ae2Nanos / 1_000_000 + " ms, AE2's bytes " + ae2.bytes()
                + ", the VM's " + vm.ae2Bytes());
    }

    private static BigWorld.Input one(AEKey key) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, 1)}, 1, null, false);
    }

    private static BigWorld.Pattern pattern(String name, AEKey output, BigWorld.Input... inputs) {
        return new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(output, 1)}, inputs);
    }

    private static void same(ICraftingPlan ae2, CraftingPlan ours, BigPlan vm, String label) {
        check(ae2.finalOutput().equals(ours.finalOutput()), label + ": output " + ours.finalOutput());
        check(ae2.simulation() == ours.simulation(), label + ": simulation");
        check(ae2.multiplePaths() == ours.multiplePaths(), label + ": multiple paths");
        check(ours.bytes() == vm.ae2Bytes(), label + ": bytes are the VM's count " + ours.bytes());
        sameCounter(ae2.usedItems(), ours.usedItems(), label + ": used");
        sameCounter(ae2.emittedItems(), ours.emittedItems(), label + ": emitted");
        sameCounter(ae2.missingItems(), ours.missingItems(), label + ": missing");
        check(new HashMap<IPatternDetails, Long>(ae2.patternTimes()).equals(new HashMap<>(ours.patternTimes())),
                label + ": crafts " + ae2.patternTimes() + " / " + ours.patternTimes());
    }

    private static void sameCounter(KeyCounter ae2, KeyCounter ours, String label) {
        check(map(ae2).equals(map(ours)), label + " " + map(ae2) + " / " + map(ours));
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
