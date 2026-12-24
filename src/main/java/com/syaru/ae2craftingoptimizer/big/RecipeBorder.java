package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * Where a mix's own rounds ended undecided ({@link RecipeMix}), the linear program of patterns solved by column
 * generation: the plans found so far are the columns of a master game ({@link RecipeColumns}, {@link RecipeGame}) whose
 * exact solution is the mix that needs the least of the most needed stock, and whose dual weighs every key's stock.
 * Each round prices the keys at weights between the master's and those whose cheapest plan cost most so far
 * ({@link Center}; one walk up) and walks down the plan by the cheapest patterns at those prices: what it costs is a
 * lower bound on the program. Where that is more than the stock is worth, the weights' proof prices are checked exactly
 * as a proof ({@link RecipeBound}). Else the plan is the next column, until the lower bound meets the master's mix (no
 * plan can do better: the program is solved), a plan comes back that was kept already at the master's own weights, or
 * the rounds stall ({@link Stall}). A mix within 1/32 of the stock is tried as an exact pass, with local moves of what
 * it ran short of ({@link RecipeSettle}), each time it needs 1/64 less than the last tried; the last mix, if better
 * than every one tried, gets one exact pass when the rounds end. Unlike the rounds before it, the master is solved
 * exactly, so the rounds close in on the border itself: an amount the program can plan is planned, one it cannot is
 * proved short, save where whole crafts or the proof's own limits (substitutes, byproducts) part from the program.
 */
final class RecipeBorder {
    private static final double SOLVED = 1e-9;
    private final RecipeMix.Parts parts;
    private final RecipeColumns columns;
    private final Tries tries = new Tries();
    private final Center center;
    private final boolean whole;
    private RecipeColumns.Master last;

    /**
     * The rounds of the mix whose parts are {@code parts}, its plans so far {@code columns}; where {@code whole}, a
     * proof ends nothing and the rounds go on until the program is solved ({@link RecipeMix#solve}).
     */
    RecipeBorder(RecipeMix.Parts parts, RecipeColumns columns, boolean whole) {
        this.parts = parts;
        this.columns = columns;
        this.whole = whole;
        this.center = new Center(parts.scarcity().shares());
    }

    /** What the rounds work toward: the amount, as the mix counts it too, its proof's weighing. */
    private record Order(BigInteger amount, double want, RecipeBound bound) {
    }

    /** The pass of {@code amount} by the shares the rounds reach, or null (none found, or proved none). */
    RecipePass solve(BigInteger amount, RecipeBound bound, RecipeSettle.Exact exact) throws PlanCancelled {
        RecipeSettle settle = new RecipeSettle(parts.run(), parts.scarcity(), exact);
        Order order = new Order(amount, parts.scarcity().count(amount), bound);
        last = columns.solve();
        int next = 1;
        while (next > 0) {
            RecipePass pass = tried(settle);
            if (pass != null) {
                return pass;
            }
            next = round(order);
            last = next > 0 ? columns.solve() : last;
        }
        return next < 0 ? null : solved(order, settle);
    }

    /** The exact pass of the last mix where it is worth one ({@link Tries#mix}) and nothing goes missing, else null. */
    private RecipePass tried(RecipeSettle settle) throws PlanCancelled {
        return tries.mix(last.value()) ? settle.pass(shares()) : null;
    }

    /**
     * When the program is solved: its best lower bound's weights weighed as a proof where it was solved whole, and the
     * last mix's exact pass where it was never tried.
     */
    private RecipePass solved(Order order, RecipeSettle settle) throws PlanCancelled {
        if (whole) {
            center.prove(order);
        }
        return tries.last(last.value()) ? settle.pass(shares()) : null;
    }

    /** The shares of the last master's mix. */
    RecipeShares shares() {
        return columns.shares(last, parts.prices().chosen());
    }

    /** The most any key's stock is needed by the last master's mix, in times its stock. */
    double value() {
        return last.value();
    }

    /**
     * One round ({@link Center}): -1 where its weights prove the amount short, 0 where the program is solved, 1 to go
     * on.
     */
    private int round(Order order) throws PlanCancelled {
        parts.run().step();
        double[] weights = center.at(last.weights());
        parts.scarcity().weigh(weights);
        parts.prices().price(false);
        double[] made = new double[parts.run().graph().procs().size()];
        RecipeFlow.Need need = parts.flow().plan(parts.prices(), order.want(), made);
        double[] loads = parts.scarcity().loads(alone(need));
        double cost = RecipeColumns.cost(loads, weights);
        if (proved(order, cost)) {
            return -1;
        }
        parts.scarcity().spend(need);
        center.saw(weights, cost);
        if (center.closes(last.value())) {
            return 0;
        }
        return columns.add(made, loads) || center.plain() ? 1 : 0;
    }

    /**
     * Whether a plan costing {@code cost} at the weights priced now proves the order short, outside a whole solve
     * (more than the stock is worth, above every cost weighed, and {@link #proves}).
     */
    private boolean proved(Order order, double cost) throws PlanCancelled {
        return cost > 1 && !whole && tries.proof(cost) && proves(order);
    }

    /**
     * Whether the weights priced now prove the order short: their proof prices (one more walk up, only where the
     * cheapest plan already costs more than the stock is worth) and the exact weighing ({@link RecipeBound}).
     */
    private boolean proves(Order order) throws PlanCancelled {
        parts.prices().price(true);
        return parts.prices().ratio(order.want()) > 1 && order.bound().proves(parts.prices().weights(), order.amount());
    }

    /** What {@code need} needs of each key's stock alone ({@link RecipeFlow.Need#alone}). */
    private double[] alone(RecipeFlow.Need need) {
        RecipeGraph.Nodes nodes = parts.run().graph().nodes();
        double[] alone = new double[nodes.size()];
        for (int node = 0; node < alone.length; node++) {
            alone[node] = need.alone(nodes, node);
        }
        return alone;
    }

    /**
     * The weights a round prices at (Wentges' smoothing of the master's dual): {@value #KEEP} of the weights whose
     * cheapest plan cost most so far (the best lower bound on the program: every mix costs at least what the cheapest
     * plan at any weights costs) and the rest of the master's, so the weights do not swing from key to key round by
     * round; the master's own weights where the round before found only a plan kept already. The first round prices
     * at the weights the mix's own rounds ended on.
     */
    private final class Center {
        private static final double KEEP = 0.95;
        private final Stall stall = new Stall();
        private double[] best;
        private double bound = -1;
        private boolean plain;
        private boolean was;

        Center(double[] first) {
            this.best = first;
        }

        /** The weights between {@code master} and the best so far. */
        double[] at(double[] master) {
            if (bound < 0) {
                return best;
            }
            was = plain;
            plain = false;
            if (was) {
                return master;
            }
            double[] weights = new double[master.length];
            for (int node = 0; node < weights.length; node++) {
                weights[node] = KEEP * best[node] + (1 - KEEP) * master[node];
            }
            return weights;
        }

        /** Takes in that the cheapest plan at {@code weights} costs {@code cost}: a lower bound on the program. */
        void saw(double[] weights, double cost) {
            if (cost > bound || bound < 0) {
                bound = cost;
                best = weights;
            }
        }

        /** Weighs the weights of the best lower bound as a proof that the order is short (kept where it proves it). */
        void prove(Order order) throws PlanCancelled {
            if (bound > 1) {
                RecipeBorder.this.parts.scarcity().weigh(best);
                RecipeBorder.this.proves(order);
            }
        }

        /**
         * Whether the best lower bound meets the master's {@code value} (no plan can do better than its mix), or the
         * rounds have stalled short of it.
         */
        boolean closes(double value) {
            return bound >= value * (1 - SOLVED) || stall.stalled(value, bound);
        }

        /** Prices the next round at the master's own weights, unless this round already did; whether it will. */
        boolean plain() {
            plain = !was;
            return plain;
        }
    }

    /** Which mixes get an exact pass, and which weights get an exact weighing. */
    private static final class Tries {
        private static final double NEAR = 1 + 1.0 / 32;
        private static final double MOVE = 1.0 / 64;
        private double below = NEAR;
        private double tried = Double.POSITIVE_INFINITY;
        private double proved = 1;

        /** Whether a mix needing {@code value} times a stock at most is worth an exact pass: within reach, below the last. */
        boolean mix(double value) {
            if (value > below) {
                return false;
            }
            below = value * (1 - MOVE);
            tried = value;
            return true;
        }

        /** Whether the last mix, needing {@code value}, is worth a pass when the rounds end: within reach, and new. */
        boolean last(double value) {
            return value <= NEAR && value < tried;
        }

        /** Whether a plan costing {@code cost} at its weights is worth an exact weighing: above every one weighed. */
        boolean proof(double cost) {
            if (cost <= proved) {
                return false;
            }
            proved = cost;
            return true;
        }
    }

    /**
     * Whether the border's rounds ({@link RecipeBorder}) have stalled: at each doubling of the rounds from
     * {@value #FIRST} on, neither the master's value has fallen nor the best lower bound risen by {@value #MOVE} of
     * itself since the doubling before. Rounds that close in move one or the other far more than that over so many
     * rounds, so they never stall; rounds that only go round (rounding at the program's limits, a plan dropped from the
     * master and found again) end there, as solved, and the mix and the lower bound they reached are used as if the
     * program were.
     */
    private static final class Stall {
        private static final int FIRST = 16;
        private static final double MOVE = 1e-5;
        private int rounds;
        private double value = Double.POSITIVE_INFINITY;
        private double bound = Double.NEGATIVE_INFINITY;

        /**
         * Takes in one more round, its master needing {@code now} and the best lower bound {@code low}; whether
         * stalled.
         */
        boolean stalled(double now, double low) {
            rounds++;
            if (rounds < FIRST || Integer.bitCount(rounds) != 1) {
                return false;
            }
            boolean moved = now < value * (1 - MOVE) || low > bound + MOVE * Math.abs(bound);
            value = now;
            bound = low;
            return !moved;
        }
    }
}
