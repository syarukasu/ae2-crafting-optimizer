package com.syaru.ae2craftingoptimizer.big;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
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
 * mix takes of a leaf over its stock nor what the proof's cost over the stock's worth came to moved by 1/16, and from
 * round 16 on near the border. Where they end undecided, their plans are the first columns of the border rounds
 * ({@link RecipeBorder}), which solve the program exactly. A round costs two walks of the graph in doubles; an exact pass, a walk in BigInteger, is
 * made only when the mix fits.
 */
final class RecipeMix {
    private final Parts parts;
    private final double[] made;
    private final double[] use;
    private RecipeShares best;
    private BigInteger reach;
    private RecipeColumns plans;

    /** What the border rounds share with the mix's own ({@link RecipeBorder}). */
    record Parts(RecipeRun run, RecipeScarcity scarcity, RecipePrices prices, RecipeFlow flow) {
    }

    /** The exact pass of the amount by {@code shares}, whatever goes missing. */
    interface Attempt {
        RecipePass plan(RecipeShares shares) throws PlanCancelled;
    }

    /** The mix on the stock of {@code stock}, its leaves weighed first where {@code greedy} ran short. */
    RecipeMix(RecipeRun run, RecipeLedger stock, RecipePass greedy) {
        RecipeGraph graph = run.graph();
        int shift = RecipeScarcity.shift(greedy.table().get(RecipeTable.DEMAND, 0));
        double[] left = new double[graph.size()];
        BitSet lacking = new BitSet();
        for (int node = 1; node < graph.size(); node++) {
            left[node] = RecipeScarcity.count(stock.left(graph.nodes().key(node)), shift);
            lacking.set(node, graph.nodes().kind(node) != RecipeGraph.Nodes.EMIT
                    && greedy.table().get(RecipeTable.LACK, node).signum() > 0);
        }
        RecipeScarcity scarcity = new RecipeScarcity(graph.nodes(), left, lacking, shift);
        RecipeSlots slots = new RecipeSlots(run, stock);
        this.parts = new Parts(run, scarcity, new RecipePrices(run, slots, scarcity), new RecipeFlow(run, left, slots));
        this.made = new double[graph.procs().size()];
        this.use = new double[graph.size()];
        this.plans = new RecipeColumns(graph.size(), graph.procs().size());
    }

    /**
     * The pass of {@code amount} with nothing missing by the shares of a mix, or null (none found, or proved none). The
     * leaves' weights carry over from an earlier amount's rounds; its plans do not.
     */
    RecipePass solve(BigInteger amount, RecipeBound bound, Attempt attempt) throws PlanCancelled {
        return solve(amount, bound, attempt, false);
    }

    /**
     * As {@link #solve(BigInteger, RecipeBound, Attempt)}; where {@code whole}, a proof that the amount is short ends
     * nothing: the rounds go on until the program is solved, so the proofs kept on the way close in on the most the
     * program can plan ({@link RecipeBound#limit}, for {@code CRAFT_LESS}).
     */
    RecipePass solve(BigInteger amount, RecipeBound bound, Attempt attempt, boolean whole) throws PlanCancelled {
        double want = parts.scarcity().count(amount);
        Progress progress = new Progress();
        Arrays.fill(made, 0);
        Arrays.fill(use, 0);
        plans = new RecipeColumns(use.length, made.length);
        for (int rounds = 1; progress.going(rounds); rounds++) {
            parts.run().step();
            parts.prices().price(true);
            boolean proved = parts.prices().ratio(want) > 1 && bound.proves(parts.prices().weights(), amount);
            if (proved && !whole) {
                return null;
            }
            RecipePass pass = round(want, rounds, progress, attempt);
            if (pass != null) {
                return pass;
            }
        }
        RecipeBorder border = new RecipeBorder(parts, plans, whole);
        RecipePass pass = border.solve(amount, bound, attempt::plan);
        best = border.shares();
        reach = reach(amount, border.value());
        return pass;
    }

    /**
     * Plans {@code want} by the chosen patterns and mixes it in; the exact pass of the round's plan, else of the mix of
     * {@code rounds}, where it is within the stock and worth trying ({@link Progress}), or null.
     */
    private RecipePass round(double want, int rounds, Progress progress, Attempt attempt) throws PlanCancelled {
        RecipeScarcity scarcity = parts.scarcity();
        double[] mine = new double[made.length];
        RecipeFlow.Need need = parts.flow().plan(parts.prices(), want, mine);
        RecipeGraph.Nodes nodes = parts.run().graph().nodes();
        double[] alone = new double[use.length];
        for (int node = 0; node < use.length; node++) {
            alone[node] = need.alone(nodes, node);
            use[node] += scarcity.clip(node, alone[node]);
        }
        for (int proc = 0; proc < made.length; proc++) {
            made[proc] += mine[proc];
        }
        plans.add(mine, scarcity.loads(alone));
        scarcity.learn(need);
        double load = scarcity.load(use, rounds);
        double planLoad = scarcity.load(alone, 1);
        int[] chosen = parts.prices().chosen();
        progress.saw(Math.min(load, planLoad), parts.prices().ratio(want));
        RecipePass pass = progress.triesPlan(planLoad, rounds, chosen)
                ? repaired(attempt, new RecipeShares(mine, chosen)) : null;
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
        parts.scarcity().learn(pass.table());
        RecipeRepair repair = new RecipeRepair(parts.run(), parts.scarcity());
        RecipePass fixed = attempt.plan(repair.shares(pass, shares.made(), shares.chosen()));
        if (!fixed.missing()) {
            return fixed;
        }
        parts.scarcity().learn(fixed.table());
        return null;
    }

    /**
     * The shares of the mix so far: the border rounds' last mix where they ran ({@link RecipeBorder}), else the rounds'
     * plans averaged (the last plan's pattern where none was made).
     */
    RecipeShares shares() {
        return best != null ? best : new RecipeShares(made, parts.prices().chosen());
    }

    /**
     * The exact pass of the amount by the mix's shares so far, else of their local moves ({@link RecipeSettle}: what
     * whole crafts run short of, moved to patterns whose stock is left), or null.
     */
    RecipePass settled(Attempt attempt) throws PlanCancelled {
        return new RecipeSettle(parts.run(), parts.scarcity(), attempt::plan).pass(shares());
    }

    /**
     * The most a mix's shares can be expected to plan ({@link RecipeVm}): what the last border rounds' amount comes to
     * over how many times its stock their last mix needs (the shares plan any amount in that proportion, whole crafts
     * aside), or null before any border rounds ran. An amount above it is one those rounds could not decide.
     */
    BigInteger reach() {
        return reach;
    }

    private static BigInteger reach(BigInteger amount, double value) {
        if (!(value > 1) || value == Double.POSITIVE_INFINITY) {
            return value > 1 ? BigInteger.ZERO : amount;
        }
        return new BigDecimal(amount).divide(new BigDecimal(value), MathContext.DECIMAL64).toBigInteger();
    }

    /** How the rounds' bounds close in. */
    private static final class Progress {
        private static final double MOVE = 1.0 / 16;
        private static final double BORDER = 1.5;
        private static final int HAND = 16;
        private double load = Double.POSITIVE_INFINITY;
        private double ratio;
        private double loadThen = Double.POSITIVE_INFINITY;
        private double ratioThen;
        private double tried = 1;
        private int plan;

        /**
         * Whether the rounds are near the border: nothing proved short, and the mix or a plan needs at most half again
         * as much of some stock as there is.
         */
        private boolean border() {
            return ratio < 1 && load <= BORDER;
        }

        /**
         * Whether round {@code rounds} is made: at each doubling from 8 on, whether a bound moved over the half; from
         * round {@value #HAND} on, not where the rounds are near the border (the border rounds close in faster there).
         */
        boolean going(int rounds) {
            if (Integer.bitCount(rounds) != 1) {
                return true;
            }
            boolean moved = rounds < 8 || load < loadThen * (1 - MOVE) || ratio > ratioThen * (1 + MOVE);
            moved = moved && !(rounds >= HAND && border());
            loadThen = load;
            ratioThen = ratio;
            return moved;
        }

        /**
         * Takes a round's bounds in: the least load of the mix and the round's plan only above one (below it, an exact
         * pass decides) and the proof's ratio only up to one (above it, the exact weighing decides), so each bound moves a
         * bounded number of times.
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
