package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.BitSet;

/**
 * Where each key's first pattern leaves something missing, the shares of patterns that plan the amount, or the proof
 * that none can ({@link RecipeVm}): the linear program of patterns played as a game between the leaves and the plans.
 * Each round prices every key under the leaves' weights ({@link RecipePrices}, one walk up); where the amount then costs
 * more than the stock is worth, the weights are checked exactly ({@link RecipeBound}) and prove it cannot plan. Else the
 * plan of the amount by every key's cheapest pattern (ties keep the service's order) is walked down
 * ({@link RecipeFlow}), every leaf it runs short of weighs more next round ({@link RecipeScarcity}), and the plans so
 * far are mixed: each key's demand shared between its patterns as they made it, which takes of each leaf what the plans
 * took on average. Where that is within the stock, an exact pass with those shares plans it ({@link RecipeShares}).
 * The rounds go on while their bounds close in: they end when, over the last half of the rounds, neither the most a
 * mix takes of a leaf over its stock nor what the proof's cost over the stock's worth came to moved by 1/16. A round
 * costs two walks of the graph in doubles; an exact pass, a walk in BigInteger, is made only when the mix fits.
 */
final class RecipeMix {
    private final RecipeRun run;
    private final RecipeScarcity scarcity;
    private final RecipePrices prices;
    private final RecipeFlow flow;
    private final double[] made;
    private final double[] use;

    /** The exact pass of the amount by {@code shares}, whatever goes missing. */
    interface Attempt {
        RecipePass plan(RecipeShares shares) throws PlanCancelled;
    }

    /** The mix on the stock of {@code stock}, its leaves weighed first where {@code greedy} ran short. */
    RecipeMix(RecipeRun run, RecipeLedger stock, RecipePass greedy) {
        RecipeGraph graph = run.graph();
        double[] left = new double[graph.size()];
        BitSet lacking = new BitSet();
        for (int node = 1; node < graph.size(); node++) {
            left[node] = stock.left(graph.nodes().key(node)).doubleValue();
            lacking.set(node, graph.nodes().kind(node) != RecipeNodes.EMIT
                    && greedy.table().get(RecipeTable.LACK, node).signum() > 0);
        }
        this.run = run;
        this.scarcity = new RecipeScarcity(graph.nodes(), left, lacking);
        RecipeSlots slots = new RecipeSlots(run, stock);
        this.prices = new RecipePrices(run, slots, scarcity);
        this.flow = new RecipeFlow(run, left, slots);
        this.made = new double[graph.procs().size()];
        this.use = new double[graph.size()];
    }

    /**
     * The pass of {@code amount} with nothing missing by the shares of a mix, or null (none found, or proved none). The
     * leaves' weights carry over from an earlier amount's rounds; its plans do not.
     */
    RecipePass solve(BigInteger amount, RecipeBound bound, Attempt attempt) throws PlanCancelled {
        double want = amount.doubleValue();
        Progress progress = new Progress();
        Arrays.fill(made, 0);
        Arrays.fill(use, 0);
        for (int rounds = 1; Double.isFinite(want) && progress.going(rounds); rounds++) {
            run.step();
            prices.price();
            if (prices.ratio(want) > 1 && bound.proves(prices.weights(), amount)) {
                return null;
            }
            RecipePass pass = round(want, rounds, progress, attempt);
            if (pass != null) {
                return pass;
            }
        }
        return null;
    }

    /**
     * Plans {@code want} by the chosen patterns and mixes it in; the exact pass of the round's plan, else of the mix of
     * {@code rounds}, where it is within the stock and worth trying ({@link Progress}), or null.
     */
    private RecipePass round(double want, int rounds, Progress progress, Attempt attempt) throws PlanCancelled {
        double[] mine = new double[made.length];
        RecipeFlow.Need need = flow.plan(prices, want, mine);
        RecipeNodes nodes = run.graph().nodes();
        double[] alone = new double[use.length];
        for (int node = 0; node < use.length; node++) {
            alone[node] = need.alone(nodes, node);
            use[node] += scarcity.clip(node, alone[node]);
        }
        for (int proc = 0; proc < made.length; proc++) {
            made[proc] += mine[proc];
        }
        scarcity.learn(need);
        double load = scarcity.load(use, rounds);
        progress.saw(load, prices.ratio(want));
        RecipePass pass = progress.triesPlan(scarcity.load(alone, 1), rounds, prices.chosen())
                ? repaired(attempt, new RecipeShares(mine, prices.chosen())) : null;
        return pass != null || !progress.tries(load) ? pass : repaired(attempt, shares());
    }

    /**
     * The exact pass by {@code shares} where nothing goes missing, else its one-pass repair ({@link RecipeRepair}): each
     * key with a choice moves to the pattern whose whole crafts take least of what the pass ran short of, or null. What
     * a pass ran short of also weighs in the rounds after (as a key a plan wanted far more of than there is).
     */
    private RecipePass repaired(Attempt attempt, RecipeShares shares) throws PlanCancelled {
        RecipePass pass = attempt.plan(shares);
        if (!pass.missing()) {
            return pass;
        }
        scarcity.learn(pass.table());
        RecipePass fixed = attempt.plan(new RecipeRepair(run, scarcity).shares(pass, shares.made(), shares.chosen()));
        if (!fixed.missing()) {
            return fixed;
        }
        scarcity.learn(fixed.table());
        return null;
    }

    /** The shares of the mix so far (the last plan's pattern where none was made). */
    RecipeShares shares() {
        return new RecipeShares(made, prices.chosen());
    }

    /** How the rounds' bounds close in. */
    private static final class Progress {
        private static final double MOVE = 1.0 / 16;
        private double load = Double.POSITIVE_INFINITY;
        private double ratio;
        private double loadThen = Double.POSITIVE_INFINITY;
        private double ratioThen;
        private double tried = 1;
        private int plan;

        /** Whether round {@code rounds} is made: at each doubling from 8 on, whether a bound moved over the half. */
        boolean going(int rounds) {
            if (Integer.bitCount(rounds) != 1) {
                return true;
            }
            boolean moved = rounds < 8 || load < loadThen * (1 - MOVE) || ratio > ratioThen * (1 + MOVE);
            loadThen = load;
            ratioThen = ratio;
            return moved;
        }

        /**
         * Takes a round's bounds in: the mix's load only above one (below it, an exact pass decides) and the proof's
         * ratio only up to one (above it, the exact weighing decides), so each bound moves a bounded number of times.
         */
        void saw(double mixLoad, double proofRatio) {
            load = Math.min(load, Math.max(1, mixLoad));
            ratio = Math.max(ratio, Math.min(1, proofRatio));
        }

        /**
         * Whether round {@code rounds}'s plan by {@code chosen}, taking {@code planLoad} times a stock at most, is worth an
         * exact pass: not the plan tried last, and within the stock, or a round 1, 2, 4, 8, ... (the floating plan leaves
         * substitutes aside, which only an exact pass sees).
         */
        boolean triesPlan(double planLoad, int rounds, int[] chosen) {
            int hash = Arrays.hashCode(chosen);
            if (planLoad > 1 && Integer.bitCount(rounds) != 1 || hash == plan) {
                return false;
            }
            plan = hash;
            return true;
        }

        /** Whether a mix taking {@code mixLoad} times a stock at most is worth an exact pass (below the last tried). */
        boolean tries(double mixLoad) {
            if (mixLoad > tried) {
                return false;
            }
            tried = mixLoad * (1 - MOVE);
            return true;
        }
    }
}
