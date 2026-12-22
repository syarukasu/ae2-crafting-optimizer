package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.big.PlannerStats;
import java.math.BigInteger;
import java.util.Map;
import java.util.Random;

/**
 * The recipe VM (3.0.3): the plans AE2's tree cannot finish in time, planned on ACO's own planner instead of being
 * handed to AE2. Each case plans on the recipe VM alone, and every plan must run as a job runs it ({@link
 * PlanExecution}: no key counted twice, none taken that is neither in stock nor made, a catalyst's or a container's
 * seed there before it goes round): a craft that makes more than a slot takes, slots that take a key in different
 * templates, a byproduct another branch consumes (in either request order), a catalyst and a container that come back,
 * a substitute in stock, a key with two patterns whose first runs short over a deep diamond, and cycles. Then random
 * networks, among them those AE2's tree cannot plan within its budget.
 */
public final class RecipeVmFixture {
    private static final long BUDGET = 2_000_000;
    private static final int RECIPE = BigCalculation.RECIPE_VM | BigCalculation.RECIPE_FIRST;
    private static int ids = 9000;

    private RecipeVmFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        remainder();
        mixedTemplates();
        byproduct(true);
        byproduct(false);
        catalyst();
        catalystOutput();
        containerLoop();
        substitute();
        twoPatternsOverDiamond();
        cycle();
        cycleWithWayOut();
        randomNetworks();
        System.out.println("Recipe VM fixture passed (remainders, mixed templates, byproducts in both orders, "
                + "catalysts, containers that go round, substitutes, two patterns over a deep diamond, cycles; random "
                + "networks: every plan runs as a job)");
    }

    private static AEKey key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, ids++, 0);
    }

    private static BigWorld.Input in(AEKey key, long template) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, template)}, 1, null, false);
    }

    private static BigWorld.Input in(AEKey key, long template, long multiplier, AEKey remaining) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, template)}, multiplier, remaining, false);
    }

    private static void add(BigWorld world, String name, GenericStack[] outputs, BigWorld.Input... inputs) {
        world.add(new BigWorld.Pattern(name, outputs, inputs));
    }

    private static GenericStack[] out(AEKey key, long amount) {
        return new GenericStack[] {new GenericStack(key, amount)};
    }

    private static GenericStack[] out(AEKey key, long amount, AEKey second, long secondAmount) {
        return new GenericStack[] {new GenericStack(key, amount), new GenericStack(second, secondAmount)};
    }

    /** The plan on the recipe VM alone; it runs as a job, and is no simulation unless {@code simulation}. */
    private static BigPlan plan(BigWorld world, AEKey root, long amount, boolean simulation, String label) {
        BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), root).engines(RECIPE)
                .run(BigInteger.valueOf(amount), false, BUDGET);
        check(plan.known(), label + ": planned");
        check(plan.is(BigPlan.SIMULATION) == simulation, label + ": simulation " + plan.is(BigPlan.SIMULATION)
                + ", missing " + plan.items().missing().entries());
        String run = PlanExecution.check(plan, root, BigInteger.valueOf(amount));
        check(run == null, label + ": " + run);
        return plan;
    }

    private static long crafts(BigPlan plan, String name) {
        long total = 0;
        for (Map.Entry<IPatternDetails, BigInteger> entry : plan.items().crafts().entrySet()) {
            total += entry.getKey().toString().equals(name) ? entry.getValue().longValueExact() : 0L;
        }
        return total;
    }

    private static long used(BigPlan plan, AEKey key) {
        return plan.items().used().get(key).longValueExact();
    }

    /** One craft makes 3 X, the root takes 2 per craft: 5 roots take 10 X, 4 crafts (12 made, 2 left over). */
    private static void remainder() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey x = key("x");
        AEKey s = key("s");
        add(world, "r", out(r, 1), in(x, 2));
        add(world, "x", out(x, 3), in(s, 1));
        world.stock.add(s, 100);
        BigPlan plan = plan(world, r, 5, false, "remainder");
        check(crafts(plan, "x") == 4 && used(plan, s) == 4, "4 crafts of X for 10: " + plan.items().crafts());
    }

    /** A takes X 2 at a time, B 3 at a time, one X in stock, X made 4 per craft: 5 asked, 1 taken, 1 craft. */
    private static void mixedTemplates() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey x = key("x");
        AEKey s = key("s");
        add(world, "r", out(r, 1), in(a, 1), in(b, 1));
        add(world, "a", out(a, 1), in(x, 2));
        add(world, "b", out(b, 1), in(x, 3));
        add(world, "x", out(x, 4), in(s, 1));
        world.stock.add(x, 1);
        world.stock.add(s, 10);
        BigPlan plan = plan(world, r, 1, false, "mixed templates");
        check(crafts(plan, "x") == 1 && used(plan, x) == 1, "the pool crafts what it lacks: " + plan.items().crafts());
    }

    /** B's craft also gives the Z that A needs: in either request order, no Z is crafted. */
    private static void byproduct(boolean consumerFirst) {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey z = key("z");
        AEKey e = key("e");
        AEKey f = key("f");
        add(world, "r", out(r, 1), consumerFirst ? in(a, 1) : in(b, 1), consumerFirst ? in(b, 1) : in(a, 1));
        add(world, "a", out(a, 1), in(z, 1));
        add(world, "z", out(z, 1), in(f, 1));
        add(world, "b", out(b, 1, z, 1), in(e, 1));
        world.stock.add(e, 10);
        world.stock.add(f, 10);
        BigPlan plan = plan(world, r, 3, false, "byproduct, consumer " + (consumerFirst ? "first" : "last"));
        check(crafts(plan, "z") == 0 && crafts(plan, "b") == 3, "B's Z feeds A: " + plan.items().crafts());
    }

    /** A catalyst slot that leaves its own key: 10 crafts need one T, crafted once from S. */
    private static void catalyst() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey t = key("t");
        AEKey c = key("c");
        AEKey s = key("s");
        add(world, "r", out(r, 1), in(t, 1, 1, t), in(c, 1));
        add(world, "t", out(t, 1), in(s, 1));
        world.stock.add(c, 10);
        world.stock.add(s, 10);
        BigPlan plan = plan(world, r, 10, false, "catalyst");
        check(crafts(plan, "t") == 1 && used(plan, s) == 1, "one catalyst for 10 crafts: " + plan.items().crafts());
    }

    /** A catalyst that is also an output: one T in stock serves 10 crafts. */
    private static void catalystOutput() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey t = key("t");
        AEKey c = key("c");
        add(world, "r", out(r, 1, t, 1), in(t, 1), in(c, 1));
        world.stock.add(t, 1);
        world.stock.add(c, 10);
        BigPlan plan = plan(world, r, 10, false, "catalyst output");
        check(used(plan, t) == 1, "one T for 10 crafts: " + plan.items().used().entries());
    }

    /** A water bucket per craft gives its bucket back; buckets make water buckets: one bucket goes round. */
    private static void containerLoop() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey filled = key("filled");
        AEKey bucket = key("bucket");
        AEKey water = key("water");
        add(world, "r", out(r, 1), in(filled, 1, 1, bucket));
        add(world, "filled", out(filled, 1), in(bucket, 1), in(water, 1));
        world.stock.add(bucket, 1);
        world.stock.add(water, 100);
        BigPlan plan = plan(world, r, 10, false, "container loop");
        check(crafts(plan, "filled") == 10 && used(plan, bucket) == 1, "one bucket goes round: "
                + plan.items().used().entries());
    }

    /** The slot takes P or Q; 3 Q in stock go first, 2 P are crafted. */
    private static void substitute() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey p = key("p");
        AEKey q = key("q");
        AEKey h = key("h");
        add(world, "r", out(r, 1), new BigWorld.Input(new GenericStack[] {new GenericStack(p, 1),
            new GenericStack(q, 1)}, 1, null, false));
        add(world, "p", out(p, 1), in(h, 1));
        world.stock.add(q, 3);
        world.stock.add(h, 10);
        BigPlan plan = plan(world, r, 5, false, "substitute");
        check(used(plan, q) == 3 && crafts(plan, "p") == 2, "the substitutes first: " + plan.items().crafts());
    }

    /**
     * M has two patterns: from C (2 in stock) and from D, D at the top of a 24-level diamond. 5 M: 2 by the first, 3 by
     * the second, nothing missing; the tree would walk 2^24 paths, the recipe VM plans it at once (also as the default
     * engines plan it, after the tree gives up).
     */
    private static void twoPatternsOverDiamond() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey m = key("m");
        AEKey c = key("c");
        AEKey[] level = new AEKey[25];
        for (int i = 0; i < level.length; i++) {
            level[i] = key("d" + i);
        }
        add(world, "r", out(r, 1), in(m, 5));
        add(world, "m1", out(m, 1), in(c, 1));
        add(world, "m2", out(m, 1), in(level[0], 1));
        for (int i = 0; i + 1 < level.length; i++) {
            add(world, "d" + i, out(level[i], 1), in(level[i + 1], 1), new BigWorld.Input(new GenericStack[] {
                new GenericStack(level[i + 1], 1)}, 1, null, false));
        }
        world.stock.add(c, 2);
        world.stock.add(level[24], 3L << 24);
        long start = System.nanoTime();
        BigPlan plan = plan(world, r, 1, false, "two patterns over a diamond");
        long recipe = (System.nanoTime() - start) / 1_000_000;
        check(crafts(plan, "m1") == 2 && crafts(plan, "m2") == 3, "2 by the first pattern, 3 by the second: "
                + crafts(plan, "m1") + "/" + crafts(plan, "m2"));
        start = System.nanoTime();
        BigPlan whole = new BigCalculation(world.service, null, BigStock.of(world.stock), r)
                .run(BigInteger.ONE, false, BUDGET);
        long defaults = (System.nanoTime() - start) / 1_000_000;
        check(whole.known() && !whole.is(BigPlan.SIMULATION), "the default engines plan it: " + whole.flags());
        check(recipe < 5_000 && defaults < 20_000, "planned at once: recipe VM " + recipe + " ms, defaults "
                + defaults + " ms");
        System.out.println("  two patterns over a 24-level diamond: recipe VM " + recipe + " ms, default engines "
                + defaults + " ms");
    }

    /** A from B, B from A: the cycle is cut, B comes from stock, the plan ends. */
    private static void cycle() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey a = key("a");
        AEKey b = key("b");
        add(world, "r", out(r, 1), in(a, 1));
        add(world, "a", out(a, 1), in(b, 1));
        add(world, "b", out(b, 1), in(a, 1));
        world.stock.add(b, 3);
        BigPlan plan = plan(world, r, 2, false, "cycle");
        check(used(plan, b) == 2 && crafts(plan, "b") == 0, "B from stock: " + plan.items().crafts());
        BigPlan shortPlan = plan(world, r, 5, true, "cycle, short");
        check(shortPlan.items().missing().get(b).longValueExact() == 2, "the 2 B stock lacks go missing");
    }

    /** B has a pattern from A (a cycle) and one from E: the cycle's pattern is left, E's crafts B. */
    private static void cycleWithWayOut() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey e = key("e");
        add(world, "r", out(r, 1), in(a, 1));
        add(world, "a", out(a, 1), in(b, 1));
        add(world, "b1", out(b, 1), in(a, 1));
        add(world, "b2", out(b, 1), in(e, 1));
        world.stock.add(e, 10);
        BigPlan plan = plan(world, r, 4, false, "cycle with a way out");
        check(crafts(plan, "b2") == 4 && crafts(plan, "b1") == 0, "E's pattern makes B: " + plan.items().crafts());
    }

    /**
     * Random networks (byproducts, containers, substitutes, emitters, cycles, several patterns): every recipe VM plan
     * runs as a job; those AE2's tree cannot plan within its budget are planned too.
     */
    private static void randomNetworks() {
        int planned = 0;
        int treeless = 0;
        int executed = 0;
        PlannerStats.reset();
        long start = System.nanoTime();
        for (int seed = 1; seed <= 3000; seed++) {
            Random random = new Random(seed);
            VmNetworks.Generated network = VmNetworks.generate(random);
            AEKey what = network.keys().get(random.nextInt(Math.min(3, network.keys().size())));
            BigInteger amount = BigInteger.valueOf(1 + random.nextInt(200));
            BigPlan recipe = new BigCalculation(network.world().service, null, BigStock.of(network.world().stock), what)
                    .engines(RECIPE).run(amount, random.nextInt(4) == 0, BUDGET);
            check(recipe.known(), "seed " + seed + ": the recipe VM plans it");
            planned++;
            BigPlan tree = VmNetworks.plan(network.world(), what, amount, false, 0);
            treeless += tree == null || tree.is(BigPlan.TOO_COMPLEX) ? 1 : 0;
            if (!recipe.is(BigPlan.SIMULATION) && total(recipe).compareTo(BigInteger.valueOf(200_000)) < 0) {
                String run = PlanExecution.check(recipe, what, recipe.amount());
                check(run == null, "seed " + seed + " (" + amount + "): " + run);
                executed++;
            }
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        System.out.println("  random networks: " + planned + " planned on the recipe VM (" + treeless
                + " beyond the tree's budget), " + executed + " run as jobs, " + ms + " ms with the tree's references");
    }

    private static BigInteger total(BigPlan plan) {
        BigInteger total = BigInteger.ZERO;
        for (BigInteger crafts : plan.items().crafts().values()) {
            total = total.add(crafts);
        }
        return total;
    }
}
