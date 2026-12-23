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
 * S1-a: the BigInteger planner. On random networks (byproducts, outputs that are inputs, container items, emitters,
 * substitutes, variants, several patterns per item, cycles, stock) every plan is known, small plans are long-safe, and
 * every plan with nothing missing runs as a job ({@link PlanExecution}), but where a slot that takes variants could
 * meet a variant the plan crafts for another slot (the job's choice between them is the job's fuzzy order, not the
 * plan's, so the run is not compared); a simple chain equals AE2's own
 * {@code CraftingCalculation} up to the largest long-safe window. Plans with amounts beyond a long are marked, exact,
 * and say what the requested item's crafts take from the level below.
 */
public final class BigPlannerFixture {
    private static final long BUDGET = 2_000_000;
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private BigPlannerFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        randomNetworks();
        overflowIsMarked();
        beyondLongIsExact();
        noBounds();
        System.out.println("S1-a BigInteger planner fixture passed");
    }

    private static void randomNetworks() {
        int planned = 0;
        int simulated = 0;
        int executed = 0;
        for (int seed = 1; seed <= 4000; seed++) {
            Random random = new Random(seed);
            Generated network = generate(random);
            AEKey what = network.items.get(random.nextInt(Math.min(3, network.items.size())));
            long amount = 1 + random.nextInt(random.nextBoolean() ? 9 : 120);
            boolean craftLess = random.nextBoolean();
            BigPlan big = big(network.world, what, BigInteger.valueOf(amount), craftLess, BigStock.of(network.world.stock));
            check(big != null && big.known(), "seed " + seed + ": planned");
            check(big.is(BigPlan.LONG_SAFE), "seed " + seed + ": a small plan is long-safe");
            planned++;
            simulated += big.is(BigPlan.SIMULATION) ? 1 : 0;
            if (!big.is(BigPlan.SIMULATION) && !variantsMeetCrafted(network)) {
                String run = PlanExecution.check(big, what, big.amount());
                check(run == null, "seed " + seed + ": " + run);
                executed++;
            }
        }
        System.out.println("  random networks: " + planned + " planned (" + simulated + " simulated, " + executed
                + " run as jobs)");
    }

    /** Whether a slot that takes variants accepts another variant of its input that a pattern makes. */
    private static boolean variantsMeetCrafted(Generated network) {
        for (List<IPatternDetails> patterns : network.world.patterns.values()) {
            for (IPatternDetails pattern : patterns) {
                for (IPatternDetails.IInput input : pattern.getInputs()) {
                    if (((BigWorld.Input) input).variants() && crafted(network, input)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean crafted(Generated network, IPatternDetails.IInput input) {
        for (GenericStack stack : input.getPossibleInputs()) {
            for (AEKey key : network.items) {
                if (key != stack.what() && key.getPrimaryKey() == stack.what().getPrimaryKey()
                        && network.world.patterns.containsKey(key)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static BigPlan big(BigWorld world, AEKey what, BigInteger amount, boolean craftLess, BigStock stock) {
        try {
            return new BigCalculation(world.service, null, stock, what).run(amount, craftLess);
        } catch (RuntimeException e) {
            return null;
        }
    }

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
        System.out.println("  overflow: marked; the largest safe window of a chain equals AE2");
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

    /** A graph past the old bounds (65,536 keys, 262,144 slots) plans whole: 70,000 keys of 4 slots each. */
    private static void noBounds() {
        BigWorld world = new BigWorld();
        AEKey[] keys = new AEKey[70_001];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new BigWorld.Key("b" + i, BigWorld.ITEMS, null, 1_000_000 + i, 0);
        }
        for (int i = 0; i + 1 < keys.length; i++) {
            AEKey next = keys[i + 1];
            world.add(pattern("b" + i, new GenericStack[] {new GenericStack(keys[i], 4)}, input(next, 1, 1),
                    input(next, 1, 1), input(next, 1, 1), input(next, 1, 1)));
        }
        world.stock.add(keys[keys.length - 1], 4);
        long start = System.nanoTime();
        BigPlan plan = big(world, keys[0], BigInteger.ONE, false, BigStock.of(world.stock));
        long millis = (System.nanoTime() - start) / 1_000_000;
        check(plan.known() && !plan.is(BigPlan.SIMULATION) && plan.items().crafts().size() == keys.length - 1,
                "70,000 keys plan whole: " + plan.flags());
        System.out.println("  no bounds: 70,000 keys, 280,000 slots planned whole in " + millis + " ms");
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

    record Generated(BigWorld world, List<AEKey> items) {
    }

    /**
     * Items 0..n-1; item i is mostly made from later items, sometimes from earlier ones (cycles AE2 cuts
     * with {@code notRecursive}). Two families of variants: one unordered, one range-searchable.
     */
    static Generated generate(Random random) {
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
