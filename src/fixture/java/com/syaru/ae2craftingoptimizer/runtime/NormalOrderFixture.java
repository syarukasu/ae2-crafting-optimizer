package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.inv.ChildCraftingSimulationState;
import appeng.crafting.inv.CraftingSimulationState;
import com.syaru.ae2craftingoptimizer.big.PlannerStats;
import com.syaru.ae2craftingoptimizer.unified.AeCalculation;
import com.syaru.ae2craftingoptimizer.unified.NormalOrder;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * AE2's own orders ({@code beginCraftingCalculation}) planned by ACO ({@link NormalOrder}) against AE2's own
 * calculation of the same order, both on AE2's {@code CraftingCalculation} built the same way: final output,
 * simulation, several paths, used, emitted, missing and pattern times equal; bytes equal wherever the plan came
 * from AE2's tree port, ACO's plan bytes otherwise. Plans AE2's types cannot hold exactly go to AE2's calculation.
 */
public final class NormalOrderFixture {
    private NormalOrderFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        randomNetworks();
        NormalOrderCases.run();
        System.out.println("normal order fixture passed");
    }

    /** AE2's calculation of a world's order as {@code beginCraftingCalculation} builds it, read reflectively. */
    record Calculation(CraftingCalculation job, boolean craftLess) implements AeCalculation {
        @Override
        public KeyCounter stock() {
            return unchecked(() -> BigWorld.list(job));
        }

        @Override
        public long amount() {
            return unchecked(() -> BigWorld.field(CraftingCalculation.class, "requestedAmount").getLong(job));
        }

        @Override
        public CraftingSimulationState state() {
            return unchecked(() -> new ChildCraftingSimulationState(BigWorld.network(job)));
        }

        @Override
        public void simulate(boolean simulate) {
            unchecked(() -> {
                BigWorld.field(CraftingCalculation.class, "simulate").setBoolean(job, simulate);
                return null;
            });
        }

        @Override
        public ICraftingPlan runAe2() {
            return unchecked(() -> BigWorld.compute(job));
        }
    }

    interface Reflective<T> {
        T get() throws ReflectiveOperationException;
    }

    static <T> T unchecked(Reflective<T> action) {
        try {
            return action.get();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** ACO's plan of an order of {@code world}, on AE2's calculation built for it. */
    static ICraftingPlan aco(BigWorld world, AEKey what, long amount, boolean craftLess)
            throws ReflectiveOperationException {
        Calculation calculation = new Calculation(world.calculation(what, amount, craftLess), craftLess);
        return new NormalOrder(calculation, world.service, null).plan();
    }

    static long engineUses() {
        return PlannerStats.PLANS.sum() + PlannerStats.SUBTREES.sum() + PlannerStats.BATCHES.sum();
    }

    /** Random networks (cycles, substitutes, variants, containers, emitters, several patterns, stock). */
    private static void randomNetworks() throws ReflectiveOperationException {
        int compared = 0;
        int byTree = 0;
        for (int seed = 1; seed <= 3000; seed++) {
            Random random = new Random(seed);
            BigPlannerFixture.Generated network = BigPlannerFixture.generate(random);
            AEKey what = network.items().get(random.nextInt(Math.min(3, network.items().size())));
            long amount = 1 + random.nextInt(random.nextBoolean() ? 9 : 120);
            boolean craftLess = random.nextBoolean();
            ICraftingPlan ae2 = ae2OrNull(network.world(), what, amount, craftLess);
            if (ae2 == null) {
                continue;
            }
            long before = engineUses();
            ICraftingPlan ours = aco(network.world(), what, amount, craftLess);
            boolean tree = engineUses() == before;
            same(ae2, ours, tree, "seed " + seed);
            compared++;
            byTree += tree ? 1 : 0;
        }
        System.out.println("  random networks: " + compared + " orders equal to AE2's calculation (" + byTree
                + " by the tree port, bytes included; " + (compared - byTree) + " on the engines)");
    }

    private static ICraftingPlan ae2OrNull(BigWorld world, AEKey what, long amount, boolean craftLess)
            throws ReflectiveOperationException {
        try {
            return world.ae2(what, amount, craftLess);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Every planned amount and flag equal; bytes too when {@code bytes}. */
    static void same(ICraftingPlan ae2, ICraftingPlan ours, boolean bytes, String label) {
        check(ae2.finalOutput().equals(ours.finalOutput()), label + ": final output " + ae2.finalOutput() + " vs "
                + ours.finalOutput());
        check(ae2.simulation() == ours.simulation(), label + ": simulation");
        check(ae2.multiplePaths() == ours.multiplePaths(), label + ": several paths");
        check(map(ae2.usedItems()).equals(map(ours.usedItems())), label + ": used " + map(ae2.usedItems()) + " vs "
                + map(ours.usedItems()));
        check(map(ae2.emittedItems()).equals(map(ours.emittedItems())), label + ": emitted");
        check(map(ae2.missingItems()).equals(map(ours.missingItems())), label + ": missing " + map(ae2.missingItems())
                + " vs " + map(ours.missingItems()));
        check(new HashMap<>(ae2.patternTimes()).equals(new HashMap<>(ours.patternTimes())), label + ": crafts "
                + ae2.patternTimes() + " vs " + ours.patternTimes());
        check(!bytes || ae2.bytes() == ours.bytes(), label + ": bytes " + ae2.bytes() + " vs " + ours.bytes());
    }

    static Map<AEKey, Long> map(KeyCounter counter) {
        Map<AEKey, Long> map = new HashMap<>();
        for (Object2LongMap.Entry<AEKey> entry : counter) {
            map.put(entry.getKey(), entry.getLongValue());
        }
        return map;
    }

    static Map<IPatternDetails, Long> crafts(ICraftingPlan plan) {
        return new HashMap<>(plan.patternTimes());
    }

    static GenericStack stack(AEKey key, long amount) {
        return new GenericStack(key, amount);
    }
}
