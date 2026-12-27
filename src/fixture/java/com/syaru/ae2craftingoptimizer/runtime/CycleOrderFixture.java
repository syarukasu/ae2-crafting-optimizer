package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Orders among recipes that go both ways (a block of ingots and ingots of a block, a gas and its liquid): whatever AE2 makes
 * whole, ACO does, unless going round a cycle makes more than it takes; and every plan runs to its end. Recipes are written
 * {@code 9ingot>block}.
 */
public final class CycleOrderFixture {
    private static final int SEEDS = 20_000;
    private static final String[] FORMS = {"a", "b", "c", "d"};
    private final BigWorld world = new BigWorld();
    private final Map<String, AEKey> keys = new LinkedHashMap<>();
    private final Map<AEKey, BigInteger> exact = new HashMap<>();

    private CycleOrderFixture(List<String> recipes) {
        for (String recipe : recipes) {
            String[] sides = recipe.split(">");
            world.add(new BigWorld.Pattern(recipe, stacks(sides[1]), Arrays.stream(stacks(sides[0]))
                    .map(in -> new BigWorld.Input(new GenericStack[] {new GenericStack(in.what(), 1)}, in.amount(), null, false))
                    .toArray(BigWorld.Input[]::new)));
        }
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        named();
        missing();
        random();
        System.out.println("Cycle order fixture passed");
    }

    private static void named() {
        for (BigInteger times : List.of(BigInteger.ONE, BigInteger.TEN.pow(9), BigInteger.TEN.pow(25).add(BigInteger.TEN))) {
            makes(times, "5a 5b 1000r", "10x", "a+b>x", "a>b", "b>a", "r>a");
            makes(times, "3block 10ore", "30ingot", "9ingot>block", "block>9ingot", "ore>ingot");
            makes(times, "4block 1000ore", "20block", "9ingot>block", "block>9ingot", "ore>ingot");
            makes(times, "5a 1000r", "100a", "a>b", "b>a", "r>b");
            makes(times, "5a 1000r", "50x", "a>x", "a>b", "b>c", "c>a", "r>b");
            makes(times, "19a 13c 19d 56r", "8x", "d>a", "a>b", "r>d", "b>a", "3d+2b>x", "b>c", "d>9c", "9c>d");
            makes(times, "1001po 1089990pu", "110pellet", "1000po>pellet", "pellet>1000po", "10pu>po");
        }
        System.out.println("  recipes both ways round, up to 10^25 times over: planned and run to the end");
    }

    /** What cannot be made is said to be missing, and stays so. */
    private static void missing() {
        CycleOrderFixture orders = new CycleOrderFixture(List.of("a>b", "b>a", "2r>a"));
        BigPlan plan = orders.stock("5a 7b 10r", BigInteger.ONE).plan("20a", BigInteger.ONE);
        check(plan.known() && plan.is(BigPlan.SIMULATION) && !plan.items().missing().isEmpty(), "7 and 5 are not 20");
        check(!orders.plan("12a", BigInteger.ONE).is(BigPlan.SIMULATION), "but 12: the order's own stock stays out of it");
    }

    private static void makes(BigInteger times, String stock, String order, String... recipes) {
        BigPlan plan = new CycleOrderFixture(List.of(recipes)).stock(stock, times).plan(order, times);
        String what = Arrays.toString(recipes) + " " + order + " x " + times + " of " + stock;
        check(plan.known() && !plan.is(BigPlan.SIMULATION), what + " lacks " + plan.items().missing().entries());
        String stuck = PlanExecution.check(plan, plan.what(), plan.amount());
        check(stuck == null, what + ": " + stuck);
    }

    private static void random() throws ReflectiveOperationException {
        int both = 0;
        int more = 0;
        int gaining = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            Random random = new Random(seed);
            int forms = 2 + random.nextInt(3);
            List<String> recipes = recipes(random, forms);
            String top = recipes.get(0).endsWith(">x") ? "x" : FORMS[random.nextInt(forms)];
            Collections.shuffle(recipes, random);
            CycleOrderFixture orders = new CycleOrderFixture(recipes).stock(stock(random, forms), BigInteger.ONE);
            long amount = 1 + random.nextInt(25);
            boolean ae2 = !orders.world.ae2(orders.key(top), amount, false).simulation();
            BigPlan plan = orders.plan(amount + top, BigInteger.ONE);
            boolean aco = plan.known() && !plan.is(BigPlan.SIMULATION);
            String what = "seed " + seed + " " + recipes + " order " + amount + top + ", " + orders.exact;
            boolean gains = ae2 && !aco && gains(recipes);
            check(!ae2 || aco || gains, "AE2 makes it: " + what);
            check(!aco || PlanExecution.check(plan, plan.what(), plan.amount()) == null, "it runs: " + what);
            both += ae2 && aco ? 1 : 0;
            more += aco && !ae2 ? 1 : 0;
            gaining += gains ? 1 : 0;
        }
        check(both > SEEDS / 3 && gaining * 1_000L < both * 5L, both + " made by both, " + gaining + " only by AE2");
        System.out.println("  random recipes both ways round: AE2 makes " + (both + gaining) + ", ACO all of them but " + gaining
                + " whose cycles make more than they take, and " + more + " more");
    }

    /** A ring of conversions, most of them both ways, one or two sources, and at times a product of one or two of them. */
    private static List<String> recipes(Random random, int forms) {
        List<String> recipes = new ArrayList<>();
        if (random.nextInt(3) > 0) {
            int first = random.nextInt(forms);
            int second = (first + 1 + random.nextInt(forms - 1)) % forms;
            recipes.add((1 + random.nextInt(3)) + FORMS[first]
                    + (random.nextBoolean() ? "+" + (1 + random.nextInt(3)) + FORMS[second] : "") + ">x");
        }
        for (int i = 0; i < (forms == 2 ? 1 : forms); i++) {
            String from = (random.nextInt(3) == 0 ? "9" : "1") + FORMS[i];
            String to = "1" + FORMS[(i + 1) % forms];
            recipes.add(from + ">" + to);
            if (random.nextInt(4) > 0) {
                recipes.add(to + ">" + from);
            }
        }
        for (int i = random.nextInt(2); i >= 0; i--) {
            recipes.add((1 + random.nextInt(2)) + (random.nextBoolean() ? "r" : "s") + ">" + (1 + random.nextInt(2))
                    + FORMS[random.nextInt(forms)]);
        }
        return recipes;
    }

    private static String stock(Random random, int forms) {
        StringBuilder stock = new StringBuilder(random.nextInt(60) + "r " + random.nextInt(60) + "s");
        for (int i = 0; i < forms; i++) {
            stock.append(random.nextInt(3) > 0 ? " " + random.nextInt(25) + FORMS[i] : "");
        }
        return stock.toString();
    }

    /** Whether the conversions go round some way that makes more than it takes. */
    private static boolean gains(List<String> recipes) {
        double[][] best = new double[FORMS.length][FORMS.length];
        for (String recipe : recipes) {
            String[] sides = recipe.split(">");
            int from = Arrays.asList(FORMS).indexOf(sides[0].substring(1));
            int to = Arrays.asList(FORMS).indexOf(sides[1].substring(1));
            if (from >= 0 && to >= 0) {
                best[from][to] = Math.max(best[from][to], (double) (sides[1].charAt(0) - '0') / (sides[0].charAt(0) - '0'));
            }
        }
        boolean gains = false;
        for (int over = 0; over < best.length; over++) {
            for (int from = 0; from < best.length; from++) {
                for (int to = 0; to < best.length; to++) {
                    best[from][to] = Math.max(best[from][to], best[from][over] * best[over][to]);
                    gains |= from == to && best[from][to] > 1.001;
                }
            }
        }
        return gains;
    }

    private CycleOrderFixture stock(String text, BigInteger times) {
        for (String each : text.split(" ")) {
            GenericStack stack = stack(each);
            if (stack.amount() > 0) {
                BigInteger amount = BigInteger.valueOf(stack.amount()).multiply(times);
                exact.put(stack.what(), amount);
                world.stock.add(stack.what(), amount.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue());
            }
        }
        return this;
    }

    private BigPlan plan(String order, BigInteger times) {
        BigStock stock = BigStock.of(world.stock);
        exact.forEach(stock::exact);
        GenericStack want = stack(order);
        return new BigCalculation(world.service, null, stock, want.what()).run(BigInteger.valueOf(want.amount()).multiply(times), false);
    }

    private AEKey key(String name) {
        return keys.computeIfAbsent(name, made -> new BigWorld.Key(made, BigWorld.ITEMS, null, keys.size(), 0));
    }

    private GenericStack[] stacks(String side) {
        return Arrays.stream(side.split("\\+")).map(this::stack).toArray(GenericStack[]::new);
    }

    /** {@code 9ingot}, or {@code ingot} for one. */
    private GenericStack stack(String text) {
        int digits = 0;
        while (Character.isDigit(text.charAt(digits))) {
            digits++;
        }
        return new GenericStack(key(text.substring(digits)), digits == 0 ? 1 : Long.parseLong(text.substring(0, digits)));
    }
}