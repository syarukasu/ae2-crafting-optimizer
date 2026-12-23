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
 * ACO's single planner (3.0.3): every pattern element on one recipe graph, no other planner before or after it. Every
 * plan must run as a job runs it ({@link PlanExecution}: no key counted twice, none taken that is neither in stock nor
 * made, a catalyst's or a container's seed there before it goes round): a craft that makes more than a slot takes,
 * slots that take a key in different templates, a byproduct another branch consumes (in either request order), a
 * catalyst that comes back (100 crafts, one catalyst) and a container that goes round, a substitute in stock, a key whose
 * first pattern runs short or fails over a 64-level diamond, an order past floating point shared between two patterns,
 * both sides of the border of the program of patterns, a seed that multiplies, cycles; then the cases of
 * {@link GraphPlannerCases} (CRAFT_LESS, simulation, planner policies, the graph cache) and random networks.
 */
public final class RecipeVmFixture {
    static final long BUDGET = 2_000_000;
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
        firstPatternFails();
        hugeOrder();
        border();
        seedLoop();
        RecipeJobFixture.run();
        cycle();
        cycleWithWayOut();
        GraphPlannerCases.run();
        randomNetworks();
        System.out.println("Graph planner fixture passed (remainders, mixed templates, byproducts in both orders, "
                + "catalysts, containers that go round, substitutes, two patterns over a deep diamond, the border, "
                + "seeds that multiply, loops the job turns over one seed for a huge order, slots of one key counted together, "
                + "cycles, CRAFT_LESS, simulations, policies, the graph cache; random networks: every plan "
                + "runs as a job)");
    }

    static AEKey key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, ids++, 0);
    }

    static BigWorld.Input in(AEKey key, long template) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, template)}, 1, null, false);
    }

    private static BigWorld.Input in(AEKey key, long template, long multiplier, AEKey remaining) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, template)}, multiplier, remaining, false);
    }

    static void add(BigWorld world, String name, GenericStack[] outputs, BigWorld.Input... inputs) {
        world.add(new BigWorld.Pattern(name, outputs, inputs));
    }

    static GenericStack[] out(AEKey key, long amount) {
        return new GenericStack[] {new GenericStack(key, amount)};
    }

    private static GenericStack[] out(AEKey key, long amount, AEKey second, long secondAmount) {
        return new GenericStack[] {new GenericStack(key, amount), new GenericStack(second, secondAmount)};
    }

    /** The plan; it runs as a job, and is no simulation unless {@code simulation}. */
    static BigPlan plan(BigWorld world, AEKey root, long amount, boolean simulation, String label) {
        BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), root)
                .run(BigInteger.valueOf(amount), false);
        check(plan.known(), label + ": planned");
        check(plan.is(BigPlan.SIMULATION) == simulation, label + ": simulation " + plan.is(BigPlan.SIMULATION)
                + ", missing " + plan.items().missing().entries());
        String run = PlanExecution.check(plan, root, BigInteger.valueOf(amount));
        check(run == null, label + ": " + run);
        return plan;
    }

    static long crafts(BigPlan plan, String name) {
        long total = 0;
        for (Map.Entry<IPatternDetails, BigInteger> entry : plan.items().crafts().entrySet()) {
            total += entry.getKey().toString().equals(name) ? entry.getValue().longValueExact() : 0L;
        }
        return total;
    }

    static long used(BigPlan plan, AEKey key) {
        return plan.items().used().get(key).longValueExact();
    }

    /**
     * The border of the program of patterns (3.0.3): on a layered network where every leaf runs out nearly together
     * ({@link VmNetworks#layered}, 16 layers of 48 keys, two patterns each), the most the stock can plan lies between
     * 876 and 878 million. 870 million plans and runs as a job; 880 million is proved short. Before, both lay in the
     * band the mix could not decide (865 to 878 million shown short, unproved).
     */
    private static void border() {
        VmNetworks.Layered network = VmNetworks.layered(new Random(7), 16, 48, 1_000_000_000L);
        plan(network.world(), network.root(), 870_000_000L, false, "border: 870 million");
        long proved = PlannerStats.PROVED.sum();
        plan(network.world(), network.root(), 880_000_000L, true, "border: 880 million");
        check(PlannerStats.PROVED.sum() == proved + 1, "border: 880 million is proved short");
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

    /** A catalyst slot that leaves its own key (remaining == primary): 100 crafts need one T, crafted once from S. */
    private static void catalyst() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey t = key("t");
        AEKey c = key("c");
        AEKey s = key("s");
        add(world, "r", out(r, 1), in(t, 1, 1, t), in(c, 1));
        add(world, "t", out(t, 1), in(s, 1));
        world.stock.add(c, 100);
        world.stock.add(s, 100);
        BigPlan plan = plan(world, r, 100, false, "catalyst");
        check(crafts(plan, "t") == 1 && used(plan, s) == 1, "one catalyst for 100 crafts: " + plan.items().crafts());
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
     * M has two patterns: from C (2 in stock) and from X0, the top of a 64-level diamond (X(i) of A(i) and B(i), each of
     * one X(i + 1); 2^64 paths to the leaf). 5 M: 2 by the first, 3 by the second, nothing missing, in milliseconds.
     */
    private static void twoPatternsOverDiamond() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey m = key("m");
        AEKey c = key("c");
        AEKey[] diamond = diamond(world, "d", 64);
        add(world, "r", out(r, 1), in(m, 5));
        add(world, "m1", out(m, 1), in(c, 1));
        add(world, "m2", out(m, 1), in(diamond[0], 1));
        world.stock.add(c, 2);
        world.stock.add(diamond[1], 6);
        long start = System.nanoTime();
        BigPlan plan = plan(world, r, 1, false, "two patterns over a diamond");
        long millis = (System.nanoTime() - start) / 1_000_000;
        check(crafts(plan, "m1") == 2 && crafts(plan, "m2") == 3, "2 by the first pattern, 3 by the second: "
                + crafts(plan, "m1") + "/" + crafts(plan, "m2"));
        check(millis < 2_000, "planned at once: " + millis + " ms");
        System.out.println("  two patterns over a 64-level diamond: " + millis + " ms");
    }

    /** {top, leaf} of a diamond of {@code depth} levels; X(i), i >= 1, makes 2 per craft, so each level crafts alike. */
    static AEKey[] diamond(BigWorld world, String name, int depth) {
        AEKey[] levels = new AEKey[depth + 1];
        for (int i = 0; i <= depth; i++) {
            levels[i] = key(name + "x" + i);
        }
        for (int i = 0; i < depth; i++) {
            AEKey left = key(name + "a" + i);
            AEKey right = key(name + "b" + i);
            add(world, name + "x" + i, out(levels[i], i == 0 ? 1 : 2), in(left, 1), in(right, 1));
            add(world, name + "a" + i, out(left, 1), in(levels[i + 1], 1));
            add(world, name + "b" + i, out(right, 1), in(levels[i + 1], 1));
        }
        return new AEKey[] {levels[0], levels[depth]};
    }

    /** M's first pattern takes C, of which there is none and no pattern: the second (over a diamond) makes all. */
    private static void firstPatternFails() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey m = key("m");
        AEKey[] diamond = diamond(world, "f", 64);
        add(world, "r", out(r, 1), in(m, 4));
        add(world, "fm1", out(m, 1), in(key("c"), 1));
        add(world, "fm2", out(m, 1), in(diamond[0], 1));
        world.stock.add(diamond[1], 8);
        BigPlan plan = plan(world, r, 1, false, "first pattern fails");
        check(crafts(plan, "fm1") == 0 && crafts(plan, "fm2") == 4, "the second pattern makes all: "
                + crafts(plan, "fm1") + "/" + crafts(plan, "fm2"));
    }

    /**
     * An order past floating point (1.5 * 10^320 M, each of M's two patterns from its own leaf, 10^320 of each in stock):
     * the first pattern alone runs short, and the mix (its counts a power of two down) shares the order between the two.
     */
    private static void hugeOrder() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey m = key("m");
        AEKey a = key("a");
        AEKey b = key("b");
        add(world, "r", out(r, 1), in(m, 1));
        add(world, "hm1", out(m, 1), in(a, 1));
        add(world, "hm2", out(m, 1), in(b, 1));
        BigInteger each = BigInteger.TEN.pow(320);
        BigInteger amount = each.multiply(BigInteger.valueOf(3)).shiftRight(1);
        BigStock stock = BigStock.of(world.stock);
        stock.exact(a, each);
        stock.exact(b, each);
        BigPlan plan = new BigCalculation(world.service, null, stock, r).run(amount, false);
        check(plan.known() && !plan.is(BigPlan.SIMULATION), "huge order: planned, missing "
                + plan.items().missing().entries());
        String run = PlanExecution.check(plan, r, amount);
        check(run == null, "huge order: " + run);
        BigInteger first = BigInteger.ZERO;
        BigInteger second = BigInteger.ZERO;
        for (Map.Entry<IPatternDetails, BigInteger> entry : plan.items().crafts().entrySet()) {
            first = entry.getKey().toString().equals("hm1") ? entry.getValue() : first;
            second = entry.getKey().toString().equals("hm2") ? entry.getValue() : second;
        }
        check(first.add(second).equals(amount) && first.compareTo(each) <= 0 && second.compareTo(each) <= 0,
                "huge order: shared within the stock: " + first + " + " + second);
        System.out.println("  an order of 1.5 * 10^320 shared between two patterns");
    }

    /**
     * A seed that multiplies (A + X makes 2 A): each craft makes one A net, the first craft's A from stock. With one A in
     * stock 10 A take 10 crafts; with none the seed goes missing (no other pattern or stock gives it).
     */
    private static void seedLoop() {
        BigWorld world = new BigWorld();
        AEKey a = key("a");
        AEKey b = key("b");
        AEKey x = key("x");
        add(world, "grow", out(a, 2), in(a, 1), in(x, 1));
        add(world, "use", out(b, 1), in(a, 1));
        world.stock.add(x, 100);
        BigPlan missing = plan(world, b, 10, true, "seed loop without a seed");
        check(missing.items().missing().get(a).longValueExact() == 1, "the seed goes missing: "
                + missing.items().missing().entries());
        world.stock.add(a, 1);
        BigPlan plan = plan(world, b, 10, false, "seed loop");
        check(crafts(plan, "grow") == 9 && used(plan, x) == 9 && used(plan, a) == 1, "9 crafts on one seed: "
                + plan.items().crafts() + " " + plan.items().used().entries());
        rootSeed(world, a, x);
        rootStock();
    }

    /**
     * The order's own key in stock meets the order's own slot as a last resort (C makes 2 C from 1 C): one order of C
     * takes the stock's C and hands both made to the requester, one more than the stock lost; three would need a second
     * craft fed by the first one's C, which the requester gets, so the second craft's C lacks.
     */
    private static void rootStock() {
        BigWorld world = new BigWorld();
        AEKey c = key("c");
        add(world, "dup", out(c, 2), in(c, 1));
        world.stock.add(c, 1);
        BigPlan one = plan(world, c, 1, false, "an order fed by its own stock");
        check(crafts(one, "dup") == 1 && used(one, c) == 1, "one craft on the stock's C: " + one.items().crafts());
        BigPlan three = plan(world, c, 3, true, "an order its own stock cannot feed");
        check(three.items().missing().get(c).longValueExact() == 1, "the second craft's C lacks: "
                + three.items().missing().entries());
    }

    /**
     * The order's own key never seeds its loop: the job hands every key it makes of the order to the requester, so the
     * one A in stock a slot may take must be made up for by more crafts, which the same slots would take again; AE2's
     * own simulation is the answer (5 crafts that lack the 5 seeds, none of the order's stock used).
     */
    private static void rootSeed(BigWorld world, AEKey a, AEKey x) {
        BigPlan plan = plan(world, a, 10, true, "an order seeded by itself");
        check(crafts(plan, "grow") == 5 && plan.items().missing().get(a).longValueExact() == 5
                && used(plan, a) == 0 && used(plan, x) == 5, "the order's key seeds nothing: " + plan.items().crafts()
                + " missing " + plan.items().missing().entries() + " used " + plan.items().used().entries());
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
        BigInteger lacking = shortPlan.items().missing().get(a).add(shortPlan.items().missing().get(b));
        check(lacking.longValueExact() == 2, "the cycle is cut, 2 go missing: " + shortPlan.items().missing().entries());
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
     * Random networks (byproducts, containers, substitutes, emitters, cycles, several patterns): every plan is known and
     * every plan with nothing missing runs as a job.
     */
    private static void randomNetworks() {
        int planned = 0;
        int executed = 0;
        PlannerStats.reset();
        long start = System.nanoTime();
        for (int seed = 1; seed <= 3000; seed++) {
            Random random = new Random(seed);
            VmNetworks.Generated network = VmNetworks.generate(random);
            AEKey what = network.keys().get(random.nextInt(Math.min(3, network.keys().size())));
            BigInteger amount = BigInteger.valueOf(1 + random.nextInt(200));
            BigPlan plan = new BigCalculation(network.world().service, null, BigStock.of(network.world().stock), what)
                    .run(amount, random.nextInt(4) == 0);
            check(plan.known(), "seed " + seed + ": planned");
            planned++;
            if (!plan.is(BigPlan.SIMULATION) && total(plan).compareTo(BigInteger.valueOf(200_000)) < 0) {
                String run = PlanExecution.check(plan, what, plan.amount());
                check(run == null, "seed " + seed + " (" + amount + "): " + run);
                executed++;
            }
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        check(PlannerStats.PLANS.sum() == planned, "every plan is the graph planner's");
        System.out.println("  random networks: " + planned + " planned, " + executed + " run as jobs, " + ms + " ms");
    }

    private static BigInteger total(BigPlan plan) {
        BigInteger total = BigInteger.ZERO;
        for (BigInteger crafts : plan.items().crafts().values()) {
            total = total.add(crafts);
        }
        return total;
    }
}
