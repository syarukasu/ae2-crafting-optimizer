package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.Arrays;

/**
 * The rounds a mix adds where its own rounds ended undecided near the border ({@link RecipeMix}): nothing proved the
 * amount short, and the mix needs at most a little more of some stock than there is. Each round weighs every key by how
 * close the mix comes to using up its stock ({@code e^(focus * load)} per item of stock, sharper round by round), plans
 * the amount by the cheapest patterns then (one walk up, one walk down), and moves the mix toward that plan by the step
 * that makes the total of those weights least (a search along the line between the two, so the step shrinks as the
 * mix settles and no plan swings it back and forth). A mix within 1/32 of the stock is tried as an exact pass, with
 * local moves of what it ran short of ({@link RecipeMove}); weights whose price of the amount is above the stock's
 * worth are checked as a proof (each round 8, 16, 24, ... and each doubling: a proof's prices cost a second sum per
 * pattern). The rounds end when no bound closes in over a doubling ({@link Bounds#going}); the best mix, if never
 * tried, gets one exact pass then.
 */
final class RecipeBorder {
    private static final double FOCUS = 2;
    private static final double MOVE = 1.0 / 64;
    private static final int SEARCH = 24;
    private static final double FAR = 40;
    private static final int PROOF = 8;
    private final RecipeRun run;
    private final RecipeScarcity scarcity;
    private final RecipePrices prices;
    private final RecipeFlow flow;
    private final double[] made;
    private final double[] use;

    /** The border rounds of a mix whose per-process items and per-key needs average {@code made} and {@code use}. */
    RecipeBorder(RecipeMix.Parts parts, double[] made, double[] use) {
        this.run = parts.run();
        this.scarcity = parts.scarcity();
        this.prices = parts.prices();
        this.flow = parts.flow();
        this.made = made;
        this.use = use;
    }

    /** The pass of {@code amount} by the shares the rounds reach, or null (none found, or proved none). */
    RecipePass solve(BigInteger amount, RecipeBound bound, RecipeSettle.Exact exact) throws PlanCancelled {
        Order order = new Order(amount, scarcity.count(amount), bound, new RecipeSettle(run, scarcity, exact));
        Bounds bounds = new Bounds(scarcity.load(use, 1));
        for (int rounds = 1; bounds.going(rounds); rounds++) {
            double ratio = price(rounds, order);
            if (ratio < 0) {
                return null;
            }
            RecipePass pass = round(order, rounds, ratio, bounds);
            if (pass != null) {
                return pass;
            }
        }
        return bounds.untried() ? order.settle().pass(shares()) : null;
    }

    /** What the rounds work toward: the amount, as the mix counts it too, its proof's weighing, its exact passes. */
    private record Order(BigInteger amount, double want, RecipeBound bound, RecipeSettle settle) {
    }

    /**
     * Weighs the keys for round {@code rounds} and prices them; the proof's ratio where it is checked this round (else
     * zero), -1 where the weights prove the amount short.
     */
    private double price(int rounds, Order order) throws PlanCancelled {
        run.step();
        scarcity.focus(scarcity.loads(use), FOCUS * Math.sqrt(rounds));
        boolean proving = Integer.bitCount(rounds) == 1 || rounds % PROOF == 0;
        prices.price(proving);
        double ratio = proving ? prices.ratio(order.want()) : 0;
        return ratio > 1 && order.bound().proves(prices.weights(), order.amount()) ? -1 : ratio;
    }

    /** Moves the mix and takes its bounds in; the exact pass of the mix where it is worth one and nothing goes missing. */
    private RecipePass round(Order order, int rounds, double ratio, Bounds bounds) throws PlanCancelled {
        double load = step(order.want(), FOCUS * Math.sqrt(rounds));
        bounds.saw(load, ratio);
        return bounds.tries(load) ? order.settle().pass(shares()) : null;
    }

    /** The shares of the mix now. */
    private RecipeShares shares() {
        return new RecipeShares(made, prices.chosen());
    }

    /**
     * Moves the mix toward the plan of {@code want} by the chosen patterns, as far as lowers the weights' total at
     * {@code focus}; the most any key's stock is needed now.
     */
    private double step(double want, double focus) {
        double[] mine = new double[made.length];
        RecipeFlow.Need need = flow.plan(prices, want, mine);
        RecipeNodes nodes = run.graph().nodes();
        double[] plan = new double[use.length];
        for (int node = 0; node < plan.length; node++) {
            plan[node] = need.alone(nodes, node);
        }
        double share = share(scarcity.loads(use), scarcity.loads(plan), focus);
        for (int node = 0; node < use.length; node++) {
            use[node] += share * (plan[node] - use[node]);
        }
        for (int proc = 0; proc < made.length; proc++) {
            made[proc] += share * (mine[proc] - made[proc]);
        }
        return scarcity.load(use, 1);
    }

    /**
     * The share of the plan in the new mix, between 0 and 1, that makes the total of {@code e^(focus * load)} over the
     * keys least, the loads moving on lines from {@code from} to {@code to} (convex in the share, searched by the sign of
     * its slope): the most needed key weighs most, and the others still count, so the mix moves where the most alone
     * would hold it.
     */
    private static double share(double[] from, double[] to, double focus) {
        int[] needed = needed(from, to);
        Line line = new Line(from, to);
        double low = 0;
        double high = 1;
        for (int search = 0; search < SEARCH; search++) {
            double middle = (low + high) / 2;
            if (slope(line, needed, middle, focus) < 0) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /** The keys needed at either end. */
    private static int[] needed(double[] from, double[] to) {
        int[] keys = new int[from.length];
        int count = 0;
        for (int node = 0; node < from.length; node++) {
            if (from[node] > 0 || to[node] > 0) {
                keys[count++] = node;
            }
        }
        return Arrays.copyOf(keys, count);
    }

    /**
     * The slope of the weights' total at {@code share} over the {@code needed} keys, scaled by the most weight (so it
     * never overflows; a key whose weight is below e^-{@value #FAR} of the most counts as none).
     */
    private static double slope(Line line, int[] needed, double share, double focus) {
        double top = 0;
        for (int node : needed) {
            top = Math.max(top, line.at(node, share));
        }
        double slope = 0;
        for (int node : needed) {
            double far = focus * (line.at(node, share) - top);
            slope += far > -FAR ? (line.to()[node] - line.from()[node]) * Math.exp(far) : 0;
        }
        return slope;
    }

    /** The keys' loads on lines from {@code from} to {@code to}. */
    private record Line(double[] from, double[] to) {
        /** {@code node}'s load at {@code share} of the way. */
        double at(int node, double share) {
            return from[node] + share * (to[node] - from[node]);
        }
    }

    /** How the border rounds' bounds close in. */
    private static final class Bounds {
        private static final double SHRINK = 0.4;
        private double load;
        private double ratio;
        private double loadThen;
        private double ratioThen;
        private double tried = 1 + 1.0 / 32;

        Bounds(double load) {
            this.load = Math.max(1, load);
            this.loadThen = this.load;
        }

        /**
         * Whether round {@code rounds} is made: at each doubling from 8 on, whether a bound moved by {@value #MOVE} over
         * the half, or the gap between a bound and one (the mix's excess over the stock, the proof's shortfall from it)
         * shrank by {@value #SHRINK}.
         */
        boolean going(int rounds) {
            if (Integer.bitCount(rounds) != 1) {
                return true;
            }
            boolean moved = rounds < 8 || load < loadThen * (1 - MOVE) || ratio > ratioThen * (1 + MOVE)
                    || load - 1 < (loadThen - 1) * (1 - SHRINK) || 1 - ratio < (1 - ratioThen) * (1 - SHRINK);
            loadThen = load;
            ratioThen = ratio;
            return moved;
        }

        /** Takes a round's bounds in: the mix's load only above one, the proof's ratio only up to one. */
        void saw(double mixLoad, double proofRatio) {
            load = Math.min(load, Math.max(1, mixLoad));
            ratio = Math.max(ratio, Math.min(1, proofRatio));
        }

        /**
         * Whether a mix taking {@code mixLoad} times a stock at most is worth an exact pass: within 1/32 of the stock
         * (the local moves see to a little more) and below the last tried.
         */
        boolean tries(double mixLoad) {
            if (mixLoad > tried) {
                return false;
            }
            tried = mixLoad * (1 - MOVE);
            return true;
        }

        /** Whether the best mix the rounds reached was never tried as an exact pass. */
        boolean untried() {
            return load > tried;
        }
    }
}
