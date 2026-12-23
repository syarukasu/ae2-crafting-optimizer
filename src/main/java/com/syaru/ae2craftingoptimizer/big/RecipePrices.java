package com.syaru.ae2craftingoptimizer.big;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;

/**
 * Every key's prices under the weights of the keys' stock ({@link RecipeScarcity}), walked up the visit order in
 * floating point. A pattern costs what its plain slots cost over what a craft makes net, its byproducts' worth taken
 * off (a proof counts only slots the stock holds no substitute of, a choice every forward slot, at its key or at the
 * stock of a cheaper substitute). A key's proof price is its cheapest usable pattern, or its own stock's weight where
 * that is less ({@link RecipeBound} weighs the same, exactly): where the amount costs more than the stock is worth at those prices,
 * the weights are a candidate proof that it cannot plan. A key's choice price also counts the stock its back slots need
 * round a cycle and its seed needs of its own key (only stock can meet them), and its stock caps it only where the
 * last plan left some of it (else another item is crafted), and where the key has a choice
 * ({@link RecipeRun#chooses}) its plan takes the first of its cheapest patterns at those prices (so ties keep the
 * service's order), else its first. One pricing costs one walk of every pattern's slots.
 */
final class RecipePrices {
    private static final int BITS = 48;
    private final RecipeRun run;
    private final RecipeSlots slots;
    private final RecipeScarcity scarcity;
    private final Table proof;
    private final Table choice;
    private final int[] chosen;

    /**
     * One price per key, whether a key's stock costs less than its patterns (its price capped by it), and what an item of
     * its stock costs (infinite where it has none, or a plan would take it all).
     */
    private record Table(double[] price, boolean[] capped, double[] stocked) {
        Table(int size) {
            this(new double[size], new boolean[size], new double[size]);
        }
    }

    RecipePrices(RecipeRun run, RecipeSlots slots, RecipeScarcity scarcity) {
        this.run = run;
        this.slots = slots;
        this.scarcity = scarcity;
        this.proof = new Table(run.graph().size());
        this.choice = new Table(run.graph().size());
        this.chosen = new int[run.graph().size()];
        Arrays.fill(chosen, -1);
    }

    /** Prices every key now, and chooses each key's pattern; the proof prices too where {@code proving}. */
    void price(boolean proving) {
        RecipeGraph graph = run.graph();
        int[] order = graph.order();
        double top = scarcity.top();
        for (int at = order.length - 1; at >= 0; at--) {
            int node = order[at];
            int kind = graph.nodes().kind(node);
            chosen[node] = -1;
            choice.stocked()[node] = scarcity.spent(node) ? Double.POSITIVE_INFINITY : scarcity.stocked(node, top);
            proof.price()[node] = kind == RecipeGraph.Nodes.LEAF ? scarcity.weight(node, top) : 0;
            choice.price()[node] = proof.price()[node];
            if (kind == RecipeGraph.Nodes.CRAFT) {
                choose(node, top, proving);
            }
        }
    }

    /** The pattern each key's plan takes. */
    int[] chosen() {
        return chosen;
    }

    /** Every key's choice price. */
    double[] values() {
        return choice.price();
    }

    /** What an item of every key's stock costs a choice (infinite where it has none, or a plan would take it all). */
    double[] stocked() {
        return choice.stocked();
    }

    /**
     * What {@code want} of the root costs over what the stock is worth at the proof prices (above one: the weights may
     * prove it cannot plan), zero where byproducts let the prices prove nothing.
     */
    double ratio(double want) {
        if (!provable()) {
            return 0;
        }
        double worth = scarcity.worth(proof.price());
        return worth > 0 ? want * proof.price()[0] / worth : proof.price()[0] > 0 ? Double.POSITIVE_INFINITY : 0;
    }

    /** Whether byproducts let the proof prices prove: none goes to a key not below, none is worth more than its slots. */
    private boolean provable() {
        for (int proc = 0; proc < run.graph().procs().size(); proc++) {
            if (run.graph().procs().usable(proc) && given(proc, proof.price()) < 0) {
                return false;
            }
        }
        return true;
    }

    private void choose(int node, double top, boolean proving) {
        RecipeGraph.Nodes nodes = run.graph().nodes();
        boolean chooses = run.chooses(node);
        double least = Double.POSITIVE_INFINITY;
        double best = Double.POSITIVE_INFINITY;
        double[] costs = new double[2];
        for (int proc = nodes.procFrom().getInt(node); proc < nodes.procTo().getInt(node); proc++) {
            costs(proc, costs, proving);
            least = Math.min(least, costs[0]);
            double cost = choice(proc, costs[1], top);
            if (takes(chooses, node, cost, best)) {
                best = cost;
                chosen[node] = proc;
            }
        }
        cap(proof, node, least, scarcity.stocked(node, top));
        cap(choice, node, best, choice.stocked()[node]);
    }

    /** What one item of {@code proc}'s key costs a choice, its slots costing {@code cost} (infinite: no candidate). */
    private double choice(int proc, double cost, double top) {
        if (!run.candidate(proc)) {
            return Double.POSITIVE_INFINITY;
        }
        return slots.alone(proc) ? cost + alone(proc, top) : cost;
    }

    /**
     * Whether a pattern costing {@code cost} is {@code node}'s now: where it has a choice, the cheapest so far; else its
     * first a pass may give demand to.
     */
    private boolean takes(boolean chooses, int node, double cost, double best) {
        return chooses ? cost < best : chosen[node] < 0 && cost < Double.POSITIVE_INFINITY;
    }

    private static void cap(Table table, int node, double cost, double stocked) {
        double price = Math.min(cost, stocked);
        table.price()[node] = price == Double.POSITIVE_INFINITY ? 0 : price;
        table.capped()[node] = stocked < cost;
    }

    /**
     * What one item of {@code proc}'s key costs by it, at least zero, into {@code costs}: first at the proof prices, its
     * plain slots only (substitutes may meet the others; infinite where it is not usable; its slots count nothing where
     * not {@code proving}), then at the choice prices,
     * every forward slot at its key's price or at the stock of a substitute that costs less
     * ({@link RecipeSlots#substitute}), as a plan takes it. One walk of its slots.
     */
    private void costs(int proc, double[] costs, boolean proving) {
        RecipeGraph.Procs procs = run.graph().procs();
        double plain = 0;
        double any = 0;
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            double slot = slots.slot(edge);
            plain += proving ? plain(edge, slot) : 0;
            any += slot > 0 ? slot * item(edge) : 0;
        }
        costs[0] = procs.usable(proc) ? net(proc, plain, proof.price()) : Double.POSITIVE_INFINITY;
        costs[1] = net(proc, any, choice.price());
    }

    /** What {@code slot} items of slot {@code edge} cost a proof: its key's proof price, a slot with substitutes none. */
    private double plain(int edge, double slot) {
        return slot > 0 && slots.plain(edge) ? slot * proof.price()[run.graph().edges().target(edge)] : 0;
    }

    /** What one item of {@code proc}'s key costs when a craft's slots cost {@code cost}, byproducts at {@code price}. */
    private double net(int proc, double cost, double[] price) {
        boolean gives = run.graph().gifts().from(proc) < run.graph().gifts().to(proc);
        return Math.max(0, cost - Math.max(0, gives ? given(proc, price) : 0)) / slots.net(proc);
    }

    /** What an item of forward slot {@code edge} costs a choice: its key, or a cheaper substitute's stock. */
    private double item(int edge) {
        int other = slots.substitute(edge, choice.price(), choice.stocked());
        return other >= 0 ? choice.stocked()[other] : choice.price()[run.graph().edges().target(edge)];
    }

    /**
     * What one item of {@code proc}'s key costs in the stock its back slots need of keys round a cycle and its seed needs
     * of its own key (only their stock can meet them).
     */
    private double alone(int proc, double top) {
        RecipeGraph graph = run.graph();
        RecipeGraph.Edges edges = graph.edges();
        int owner = graph.procs().owner(proc);
        double cost = slots.seed(proc) > 0 ? slots.seed(proc) * scarcity.weight(owner, top) : 0;
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            int target = edges.target(edge);
            boolean round = target >= 0 && !edges.forward(edge) && target != owner;
            cost += round ? (double) edges.units(edge) * edges.template(edge) * scarcity.weight(target, top) : 0;
        }
        return cost / slots.net(proc);
    }

    /**
     * What {@code proc}'s byproducts are worth per craft at {@code price}, -1 where one goes to a key not below it or
     * they are worth more than its slots.
     */
    private double given(int proc, double[] price) {
        RecipeGraph graph = run.graph();
        RecipeByproducts gifts = graph.gifts();
        int owner = graph.position()[graph.procs().owner(proc)];
        double worth = 0;
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            if (graph.position()[gifts.target(gift)] <= owner) {
                return -1;
            }
            worth += gifts.amount(gift) * price[gifts.target(gift)];
        }
        return worth;
    }

    /**
     * The proof weights now as exact integers, the lightest scaled to {@value #BITS} bits: every leaf's, and the cap of
     * every key whose stock costs less than its patterns ({@link RecipeBound#proves}).
     */
    BigInteger[] weights() {
        double[] price = proof.price();
        int least = least();
        BigInteger[] weights = new BigInteger[price.length];
        for (int node = 0; node < price.length; node++) {
            weights[node] = weighs(node) ? scaled(price[node], BITS - least)
                    : proof.capped()[node] ? BigInteger.ZERO : null;
        }
        return weights;
    }

    /** The least binary exponent of a weight {@link #weights} gives. */
    private int least() {
        int least = Integer.MAX_VALUE;
        for (int node = 0; node < proof.price().length; node++) {
            least = weighs(node) ? Math.min(least, Math.getExponent(proof.price()[node])) : least;
        }
        return least;
    }

    private boolean weighs(int node) {
        return proof.price()[node] > 0
                && (proof.capped()[node] || run.graph().nodes().kind(node) == RecipeGraph.Nodes.LEAF);
    }

    /** {@code value} times 2 to the {@code bits}, rounded down. */
    private static BigInteger scaled(double value, int bits) {
        BigDecimal exact = new BigDecimal(value);
        BigDecimal power = new BigDecimal(BigInteger.ONE.shiftLeft(Math.abs(bits)));
        return (bits >= 0 ? exact.multiply(power) : exact.divide(power)).toBigInteger();
    }
}
