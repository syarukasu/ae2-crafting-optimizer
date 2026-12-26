package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.plan.NormalOrders;
import com.syaru.ae2craftingoptimizer.unified.plan.VmPlans;
import com.syaru.ae2craftingoptimizer.unified.submit.PlanSlotsProbe;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingPlan;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * A normal order ({@code beginCraftingCalculation}, any positive long) planned by ACO's planner and built
 * as AE2's plan ({@link VmPlans}, through AE2's own {@code buildCraftingPlan} on a calculation AE2's constructor makes,
 * which reads the plan's own flags), with either of AE2's strategies (one order in four crafts less): on random
 * networks (several paths, surplus of multi-output patterns, shortfalls that make a simulation or a smaller amount,
 * substitutes, container items, emitters, cycles) the plan built as AE2's carries the output, the simulation and
 * multiple path flags, the bytes and every used, emitted, missing and crafted amount of ACO's plan; on a deep diamond
 * DAG whose tree AE2 walks path by path it also equals AE2's own {@code CraftingCalculation}. A plan
 * not long-safe ends the order with an error and is not built.
 */
public final class NormalOrderFixture {
    private static final long BUDGET = 2_000_000;
    private static final int DEPTH = 14;

    private NormalOrderFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        randomOrdersEqualAe2();
        deepDiamondEqualsAe2();
        noRequester();
        slotsReachTheCpu();
        StartPlanCases.run();
        System.out.println("Normal order fixture passed");
    }

    private static void randomOrdersEqualAe2() throws ReflectiveOperationException {
        int compared = 0;
        int simulated = 0;
        int multi = 0;
        int unbuilt = 0;
        int lessCompared = 0;
        int reduced = 0;
        for (int seed = 1; seed <= 3000; seed++) {
            Random random = new Random(seed);
            BigPlannerFixture.Generated network = BigPlannerFixture.generate(random);
            AEKey what = network.items().get(random.nextInt(Math.min(3, network.items().size())));
            long amount = 1 + random.nextInt(random.nextBoolean() ? 9 : 120);
            boolean craftLess = seed % 4 == 0;
            BigPlan vm = vm(network.world(), what, amount, craftLess);
            if (vm == null || !vm.is(BigPlan.LONG_SAFE)) {
                unbuilt++;
                continue;
            }
            CraftingPlan ours = network.world().built(what, amount, craftLess, vm);
            carries(ours, vm, "seed " + seed + (craftLess ? " (craft less)" : ""));
            compared++;
            lessCompared += craftLess ? 1 : 0;
            reduced += craftLess && ours.finalOutput().amount() < amount ? 1 : 0;
            simulated += ours.simulation() ? 1 : 0;
            multi += ours.multiplePaths() ? 1 : 0;
        }
        check(compared > 2000 && simulated > 200 && multi > 200 && lessCompared > 400 && reduced > 0,
                "the random orders cover the planner: " + compared + " compared, " + simulated + " simulated, " + multi
                + " with several paths, " + lessCompared + " crafting less (" + reduced + " reduced)");
        System.out.println("  random orders: " + compared + " plans built as AE2's carry ACO's plan (" + simulated
                + " simulated, " + multi + " with several paths, " + lessCompared + " crafting less of which " + reduced
                + " reduced, " + unbuilt + " not built)");
    }

    private static BigPlan vm(BigWorld world, AEKey what, long amount, boolean craftLess) {
        try {
            return new BigCalculation(world.service, null, BigStock.of(world.stock), what)
                    .run(BigInteger.valueOf(amount), craftLess);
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

    /**
     * An order with no requester has no action source: ACO plans it on no stock (every input crafted or missing) and
     * builds its plan as AE2's on a calculation whose requester is absent, never AE2's own calculation.
     */
    private static void noRequester() {
        BigWorld world = new BigWorld();
        AEKey root = new BigWorld.Key("plate", BigWorld.ITEMS, null, 1, 0);
        AEKey ingot = new BigWorld.Key("ingot", BigWorld.ITEMS, null, 2, 0);
        AEKey ore = new BigWorld.Key("ore", BigWorld.ITEMS, null, 3, 0);
        world.add(pattern("plate", root, one(ingot), one(ingot)));
        world.add(pattern("ingot", ingot, one(ore)));
        world.stock.add(ore, 100);
        BigPlan vm = new BigCalculation(world.service, null, BigStock.of(new KeyCounter()), root)
                .run(BigInteger.valueOf(3), false);
        check(vm.is(BigPlan.SIMULATION) && vm.items().missing().get(ore).longValueExact() == 6,
                "no requester plans on no stock: " + vm.items().missing().entries());
        NormalOrders.Request sourced = world.request(root, 3);
        NormalOrders.Request request = new NormalOrders.Request(sourced.grid(), null, null, sourced.output());
        CraftingPlan built = VmPlans.build(request, CalculationStrategy.REPORT_MISSING_ITEMS, vm);
        carries(built, vm, "no requester");
        System.out.println("  no requester: planned on no stock and built as AE2's plan, " + built.missingItems().size()
                + " key missing");
    }

    /**
     * A normal order's plan reaches its CPU as AE2's own plan object; the planner's choice for each task's slots goes with
     * it to the job, and a plan another mod changed (a task's count) gets none for that task.
     */
    private static void slotsReachTheCpu() {
        BigWorld world = new BigWorld();
        AEKey root = new BigWorld.Key("gear", BigWorld.ITEMS, null, 1, 0);
        AEKey ingot = new BigWorld.Key("ingot", BigWorld.ITEMS, null, 2, 0);
        AEKey ore = new BigWorld.Key("ore", BigWorld.ITEMS, null, 3, 0);
        world.add(pattern("gear", root, one(ingot), one(ingot)));
        world.add(pattern("ingot", ingot, one(ore)));
        world.stock.add(ore, 100);
        world.stock.add(ingot, 1);
        BigPlan vm = new BigCalculation(world.service, null, BigStock.of(world.stock), root)
                .run(BigInteger.valueOf(3), false);
        CraftingPlan built = VmPlans.build(world.request(root, 3), CalculationStrategy.REPORT_MISSING_ITEMS, vm);
        List<String> takes = PlanSlotsProbe.takes(built);
        check(takes.contains("gear: 0 ingot=3 1 ingot=3") && takes.contains("ingot: 0 ore=5"),
                "every task carries its slots' keys: " + takes);
        Map<IPatternDetails, Long> times = new LinkedHashMap<>(built.patternTimes());
        times.replaceAll((pattern, count) -> count + 1);
        CraftingPlan changed = new CraftingPlan(built.finalOutput(), built.bytes(), built.simulation(),
                built.multiplePaths(), built.usedItems(), built.emittedItems(), built.missingItems(), times);
        check(PlanSlotsProbe.takes(changed).stream().allMatch(task -> task.endsWith(" none")),
                "a plan another mod changed carries none: " + PlanSlotsProbe.takes(changed));
        System.out.println("  slot choices: " + takes + " reach the CPU with the plan");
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
        check(ours.bytes() == vm.ae2Bytes() && ours.bytes() == ae2.bytes(), label + ": bytes " + ours.bytes() + " are AE2's "
                + ae2.bytes());
        sameCounter(ae2.usedItems(), ours.usedItems(), label + ": used");
        sameCounter(ae2.emittedItems(), ours.emittedItems(), label + ": emitted");
        sameCounter(ae2.missingItems(), ours.missingItems(), label + ": missing");
        check(new HashMap<IPatternDetails, Long>(ae2.patternTimes()).equals(new HashMap<>(ours.patternTimes())),
                label + ": crafts " + ae2.patternTimes() + " / " + ours.patternTimes());
    }

    /** The plan built as AE2's carries every field of ACO's plan. */
    private static void carries(CraftingPlan built, BigPlan vm, String label) {
        check(built.finalOutput().what().equals(vm.what())
                && built.finalOutput().amount() == vm.amount().longValueExact(), label + ": output");
        check(built.bytes() == vm.ae2Bytes(), label + ": bytes");
        check(built.simulation() == vm.is(BigPlan.SIMULATION), label + ": simulation");
        check(built.multiplePaths() == vm.is(BigPlan.MULTIPLE_PATHS), label + ": multiple paths");
        check(map(built.usedItems()).equals(longs(vm.items().used())), label + ": used");
        check(map(built.emittedItems()).equals(longs(vm.items().emitted())), label + ": emitted");
        check(map(built.missingItems()).equals(longs(vm.items().missing())), label + ": missing");
        Map<IPatternDetails, Long> crafts = new HashMap<>();
        vm.items().crafts().forEach((pattern, count) -> crafts.put(pattern, count.longValueExact()));
        check(new HashMap<IPatternDetails, Long>(built.patternTimes()).equals(crafts), label + ": crafts");
    }

    private static Map<AEKey, Long> longs(com.syaru.ae2craftingoptimizer.big.BigCounter counter) {
        Map<AEKey, Long> amounts = new HashMap<>();
        counter.entries().forEach(entry -> {
            if (entry.getValue().signum() != 0) {
                amounts.put(entry.getKey(), entry.getValue().longValueExact());
            }
        });
        return amounts;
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
