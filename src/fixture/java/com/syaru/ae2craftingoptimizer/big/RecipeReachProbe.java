package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Map;
import java.util.TreeMap;

/**
 * An order's path search and what is made of it, a part at a time ({@link RecipeReach}, {@link RecipeCuts}, {@link
 * RecipeShares}), the processes by the names of their patterns.
 */
public final class RecipeReachProbe {
    private final BigCalculation calc;
    private final BigStock stock;
    private final RecipeRun run;

    /** The order of {@code calc}, on {@code stock}. */
    public RecipeReachProbe(BigCalculation calc, BigStock stock) {
        this.calc = calc;
        this.stock = stock;
        try {
            RecipeGraph graph = RecipeGraph.compile(calc.world(), calc.what());
            this.run = new RecipeRun(graph, calc.policies(), RecipeViable.running(graph, ledger()));
        } catch (PlanCancelled cancelled) {
            throw new AssertionError(cancelled);
        }
    }

    private RecipeLedger ledger() {
        AEKey what = calc.what();
        return new RecipeLedger(stock, what, calc.world());
    }

    /** The crafts found for {@code amount}, none where it gives up. */
    public Map<String, Double> crafts(BigInteger amount) {
        try {
            return named(RecipeReach.crafts(run, ledger(), amount));
        } catch (PlanCancelled cancelled) {
            throw new AssertionError(cancelled);
        }
    }

    /** What is left of {@code crafts} once the cycles are taken out. */
    public Map<String, Double> straight(Map<String, Double> crafts) {
        double[] each = each(crafts);
        RecipeCuts.along(run.graph(), calc.world(), each);
        return named(each);
    }

    /** What {@code pattern} makes of {@code items} asked, by {@code crafts}. */
    public BigInteger share(Map<String, Double> crafts, String pattern, BigInteger items) {
        RecipeShares shares = RecipeCuts.shares(run.graph(), each(crafts));
        BigInteger made = null;
        for (int proc = 0; proc < run.graph().procs().size(); proc++) {
            made = name(proc).equals(pattern) ? shares.items(run, proc, items) : made;
        }
        return made;
    }

    private String name(int proc) {
        return run.graph().procs().pattern(proc).toString();
    }

    private double[] each(Map<String, Double> crafts) {
        double[] each = new double[run.graph().procs().size()];
        for (int proc = 0; proc < each.length; proc++) {
            each[proc] = crafts.getOrDefault(name(proc), 0.0);
        }
        return each;
    }

    private Map<String, Double> named(double[] crafts) {
        Map<String, Double> named = new TreeMap<>();
        for (int proc = 0; proc < crafts.length; proc++) {
            named.put(name(proc), crafts[proc]);
        }
        return named;
    }
}