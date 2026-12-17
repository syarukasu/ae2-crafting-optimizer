package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * S1-a: the BigInteger planner against AE2's own {@code CraftingCalculation}. On random networks
 * (byproducts, outputs that are inputs, container items, emitters, substitutes, variants, several
 * patterns per item, cycles, stock) every plan the planner marks long-safe equals AE2's plan field by
 * field. Plans with amounts beyond a long are marked, exact, and say what the requested item's crafts
 * take from the level below.
 */
public final class BigPlannerFixture {
    private static final long BUDGET = 400_000;
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private BigPlannerFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        randomNetworksEqualAe2();
        overflowIsMarked();
        beyondLongIsExact();
        tooComplexIsMarked();
        System.out.println("S1-a BigInteger planner fixture passed");
    }

    private static void randomNetworksEqualAe2() throws ReflectiveOperationException {
        int compared = 0;
        int simulated = 0;
        int multi = 0;
        int failures = 0;
        int first = Integer.getInteger("aco.bigSeed", 1);
        int last = Integer.getInteger("aco.bigSeed", 4000);
        for (int seed = first; seed <= last; seed++) {
            Random random = new Random(seed);
            Generated network = generate(random);
            AEKey what = network.items.get(random.nextInt(Math.min(3, network.items.size())));
            long amount = 1 + random.nextInt(random.nextBoolean() ? 9 : 120);
            boolean craftLess = random.nextBoolean();
            BigPlan big = big(network.world, what, BigInteger.valueOf(amount), craftLess, BigStock.of(network.world.stock));
            if (big == null) {
                failures++;
                check(ae2Fails(network.world, what, amount, craftLess), "seed " + seed + ": only the port failed");
                continue;
            }
            if (big.is(BigPlan.TOO_COMPLEX)) {
                continue;
            }
            check(big.is(BigPlan.LONG_SAFE), "seed " + seed + ": a small plan is long-safe");
            ICraftingPlan ae2 = network.world.ae2(what, amount, craftLess);
            BigPlan tree = new BigCalculation(network.world.service, null, BigStock.of(network.world.stock), what)
                    .engines(0).run(BigInteger.valueOf(amount), craftLess, BUDGET);
            assertSame(ae2, tree, "seed " + seed + " (tree planner)");
            assertAmounts(ae2, big, "seed " + seed);
            compared++;
            simulated += ae2.simulation() ? 1 : 0;
            multi += ae2.multiplePaths() ? 1 : 0;
        }
        check(first == last || compared > 3000 && simulated > 300 && multi > 300, "the random networks cover the planner: " + compared
                + " compared, " + simulated + " simulated, " + multi + " with several paths");
        System.out.println("  random networks: " + compared + " plans equal to AE2 (" + simulated + " simulated, "
                + multi + " with several paths, " + failures + " failing in both)");
    }

    private static BigPlan big(BigWorld world, AEKey what, BigInteger amount, boolean craftLess, BigStock stock) {
        try {
            return new BigCalculation(world.service, null, stock, what).run(amount, craftLess, BUDGET);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean ae2Fails(BigWorld world, AEKey what, long amount, boolean craftLess)
            throws ReflectiveOperationException {
        try {
            world.ae2(what, amount, craftLess);
            return false;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** The tree planner against AE2: every field, the byte count included. */
    private static void assertSame(ICraftingPlan ae2, BigPlan big, String label) {
        check(ae2.bytes() == big.ae2Bytes() && BigInteger.valueOf(ae2.bytes()).equals(big.bytes()),
                label + ": bytes " + ae2.bytes() + " / " + big.ae2Bytes() + " / " + big.bytes());
        assertAmounts(ae2, big, label);
    }

    /**
     * The planner with its engines against AE2: every planned amount and flag (the DAG VM counts the plan's
     * bytes over its keys, not over AE2's tree paths).
     */
    private static void assertAmounts(ICraftingPlan ae2, BigPlan big, String label) {
        check(ae2.finalOutput().what() == big.what()
                && BigInteger.valueOf(ae2.finalOutput().amount()).equals(big.amount()), label + ": amount");
        check(ae2.simulation() == big.is(BigPlan.SIMULATION), label + ": simulation");
        check(ae2.multiplePaths() == big.is(BigPlan.MULTIPLE_PATHS), label + ": multiple paths");
        sameCounter(ae2.usedItems(), big.items().used(), label + ": used");
        sameCounter(ae2.emittedItems(), big.items().emitted(), label + ": emitted");
        sameCounter(ae2.missingItems(), big.items().missing(), label + ": missing");
        Map<IPatternDetails, BigInteger> crafts = new HashMap<>();
        ae2.patternTimes().forEach((details, times) -> crafts.put(details, BigInteger.valueOf(times)));
        check(crafts.equals(new HashMap<>(big.items().crafts())), label + ": crafts " + crafts + " / "
                + big.items().crafts());
    }

    private static void sameCounter(KeyCounter ae2, BigCounter big, String label) {
        Map<AEKey, BigInteger> expected = new HashMap<>();
        for (Object2LongMap.Entry<AEKey> entry : ae2) {
            expected.put(entry.getKey(), BigInteger.valueOf(entry.getLongValue()));
        }
        Map<AEKey, BigInteger> actual = new HashMap<>();
        big.entries().forEach(entry -> actual.put(entry.getKey(), entry.getValue()));
        check(expected.equals(actual), label + " " + expected + " / " + actual);
    }

    /** Amounts AE2 would wrap are marked; the window below them stays exact and equal to AE2. */
    private static void overflowIsMarked() throws ReflectiveOperationException {
        Chain chain = chain(1_000_000, 1_000_000, 1);
        BigInteger huge = BigInteger.valueOf(20_000_000);
        BigPlan wide = big(chain.world, chain.top, huge, false, BigStock.of(chain.world.stock));
        check(!wide.is(BigPlan.LONG_SAFE), "1e6 * 1e6 * 2e7 leaf items do not fit a long");
        check(wide.items().missing().get(chain.leaf).equals(huge.multiply(BigInteger.TEN.pow(12))),
                "the missing leaf amount is exact");
        BigInteger window = BigInteger.valueOf(9_000_000);
        BigPlan fits = big(chain.world, chain.top, window, false, BigStock.of(chain.world.stock));
        check(fits.is(BigPlan.LONG_SAFE), "9e18 leaf items fit");
        ICraftingPlan window9 = chain.world.ae2(chain.top, window.longValueExact(), false);
        assertAmounts(window9, fits, "the window below the limit");
        assertSame(window9, new BigCalculation(chain.world.service, null, BigStock.of(chain.world.stock), chain.top)
                .engines(0).run(window, false, BUDGET), "the window below the limit (tree planner)");

        BigWorld world = new BigWorld();
        AEKey top = key("top", 0);
        AEKey a = key("a", 0);
        AEKey b = key("b", 0);
        world.add(pattern("top", new GenericStack[] {new GenericStack(top, 1)}, input(a, 1, 5_000_000_000L),
                input(b, 1, 5_000_000_000L)));
        BigPlan heavy = big(world, top, BigInteger.valueOf(1_000_000_000), false, BigStock.of(world.stock));
        check(heavy.items().missing().get(a).equals(BigInteger.valueOf(5_000_000_000_000_000_000L)),
                "every amount fits a long");
        check(!heavy.is(BigPlan.LONG_SAFE) && heavy.bytes().compareTo(LONG_MAX) > 0,
                "a plan whose bytes alone exceed a long is marked");
        System.out.println("  overflow: marked; the largest safe window equals AE2");
    }

    /** An order beyond a long, with exact stock: every amount is exact; root needs are what staging makes. */
    private static void beyondLongIsExact() {
        Chain chain = chain(1000, 1000, 3);
        BigInteger amount = BigInteger.TWO.pow(80);
        BigStock stock = BigStock.of(chain.world.stock);
        BigInteger leafStock = BigInteger.TWO.pow(110);
        stock.exact(chain.leaf, leafStock);
        BigPlan plan = big(chain.world, chain.top, amount, false, stock);
        BigInteger crafts = amount.add(BigInteger.TWO).divide(BigInteger.valueOf(3));
        BigInteger leaf = crafts.multiply(BigInteger.valueOf(1_000_000));
        check(!plan.is(BigPlan.LONG_SAFE) && !plan.is(BigPlan.SIMULATION), "2^80 is planned without anything missing");
        check(plan.items().used().get(chain.leaf).equals(leaf), "used leaf items: ceil(2^80 / 3) * 1e6");
        check(plan.items().crafts().get(chain.patterns.get(0)).equals(crafts), "top crafts: ceil(2^80 / 3)");
        check(plan.items().rootNeeds().get(chain.mid).equals(crafts.multiply(BigInteger.valueOf(1000))),
                "root needs: what the top crafts take");
        BigPlan missing = big(chain.world, chain.top, amount, false, BigStock.of(chain.world.stock));
        check(missing.is(BigPlan.SIMULATION) && missing.items().missing().get(chain.leaf).equals(leaf),
                "without stock the whole leaf amount is missing");
        System.out.println("  beyond a long: exact plan for 2^80");
    }

    private static void tooComplexIsMarked() {
        Chain chain = chain(2, 2, 1);
        // The tree planner's own budget (the DAG VM, which takes no steps, is switched off here).
        BigPlan plan = new BigCalculation(chain.world.service, null, BigStock.of(chain.world.stock), chain.top)
                .engines(0).run(BigInteger.TEN, false, 2);
        check(plan.is(BigPlan.TOO_COMPLEX) && !plan.is(BigPlan.LONG_SAFE), "a plan over budget is too complex");
        System.out.println("  step budget: marked too complex");
    }

    private record Chain(BigWorld world, AEKey top, AEKey mid, AEKey leaf, List<IPatternDetails> patterns) {
    }

    /** top <- {@code a} mid (making {@code topOut}); mid <- {@code b} leaf. */
    private static Chain chain(long a, long b, long topOut) {
        BigWorld world = new BigWorld();
        AEKey top = key("top", 0);
        AEKey mid = key("mid", 0);
        AEKey leaf = key("leaf", 0);
        BigWorld.Pattern first = pattern("top", new GenericStack[] {new GenericStack(top, topOut)}, input(mid, 1, a));
        BigWorld.Pattern second = pattern("mid", new GenericStack[] {new GenericStack(mid, 1)}, input(leaf, 1, b));
        world.add(first);
        world.add(second);
        return new Chain(world, top, mid, leaf, List.of(first, second));
    }

    private static BigWorld.Key key(String name, int type) {
        return new BigWorld.Key(name, type == 0 ? BigWorld.ITEMS : BigWorld.FLUIDS, null, 0, 0);
    }

    private static BigWorld.Input input(AEKey key, long amount, long multiplier) {
        return new BigWorld.Input(new GenericStack[] {new GenericStack(key, amount)}, multiplier, null, false);
    }

    private static BigWorld.Pattern pattern(String name, GenericStack[] outputs, BigWorld.Input... inputs) {
        return new BigWorld.Pattern(name, outputs, inputs);
    }

    private record Generated(BigWorld world, List<AEKey> items) {
    }

    /**
     * Items 0..n-1; item i is mostly made from later items, sometimes from earlier ones (cycles AE2 cuts
     * with {@code notRecursive}). Two families of variants: one unordered, one range-searchable.
     */
    private static Generated generate(Random random) {
        BigWorld world = new BigWorld();
        List<AEKey> items = new ArrayList<>();
        Object unordered = new Object();
        Object ranged = new Object();
        int count = 4 + random.nextInt(6);
        for (int i = 0; i < count; i++) {
            int kind = random.nextInt(6);
            Object family = kind == 0 ? unordered : kind == 1 ? ranged : null;
            items.add(new BigWorld.Key("k" + i, random.nextInt(5) == 0 ? BigWorld.FLUIDS : BigWorld.ITEMS, family,
                    1 + random.nextInt(90), kind == 1 ? 100 : 0));
        }
        for (int i = 0; i < count; i++) {
            if (i > 0 && random.nextInt(7) == 0) {
                world.emitters.add(items.get(i));
                continue;
            }
            int patterns = i == count - 1 ? random.nextInt(2) : random.nextInt(3);
            for (int p = 0; p < patterns; p++) {
                world.add(randomPattern(random, items, i, "p" + i + "_" + p));
            }
            if (random.nextInt(3) == 0) {
                world.stock.add(items.get(i), random.nextInt(random.nextBoolean() ? 6 : 200));
            }
        }
        return new Generated(world, items);
    }

    private static BigWorld.Pattern randomPattern(Random random, List<AEKey> items, int index, String name) {
        int count = items.size();
        List<GenericStack> outputs = new ArrayList<>();
        outputs.add(new GenericStack(items.get(index), 1 + random.nextInt(3)));
        if (random.nextInt(4) == 0) {
            outputs.add(new GenericStack(items.get(random.nextInt(count)), 1 + random.nextInt(2)));
        }
        BigWorld.Input[] inputs = new BigWorld.Input[1 + random.nextInt(3)];
        for (int x = 0; x < inputs.length; x++) {
            int from = random.nextInt(8) == 0 ? random.nextInt(count) : Math.min(count - 1, index + 1
                    + random.nextInt(Math.max(1, count - index - 1)));
            long amount = 1 + random.nextInt(3);
            GenericStack[] possible = random.nextInt(4) == 0
                    ? new GenericStack[] {new GenericStack(items.get(from), amount),
                            new GenericStack(items.get(random.nextInt(count)), random.nextBoolean() ? amount : amount + 1)}
                    : new GenericStack[] {new GenericStack(items.get(from), amount)};
            AEKey remaining = random.nextInt(6) == 0 ? items.get(random.nextInt(count)) : null;
            inputs[x] = new BigWorld.Input(possible, 1 + random.nextInt(2), remaining, random.nextInt(3) == 0);
        }
        return pattern(name, outputs.toArray(GenericStack[]::new), inputs);
    }
}
