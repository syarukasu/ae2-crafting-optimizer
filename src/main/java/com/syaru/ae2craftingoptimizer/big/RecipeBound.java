package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * A proof that no choice between patterns plans an amount with nothing missing, so a careful pass need not try
 * ({@link RecipeVm}). It weighs leaves (the leaves the greedy pass ran short of, together and then one by one) and gives
 * every key the least weight of leaves one item of it can cost: per pattern, what its slots cost over what a craft makes
 * net, its byproducts' worth taken off, the cheapest usable pattern counting, rounded down. Then every plan with nothing
 * missing has the amount's cost at most the worth of the stock it can take, whatever it chooses: a craft never costs less
 * than its key's weight, a craft's surplus only meets its own key, a slot with substitutes, a slot that goes back and
 * the first craft's seed only add to what is taken. So an amount whose cost is more than the stock's worth cannot plan
 * without something missing. Where a pattern gives a byproduct to a key not below it, or its byproducts are worth more
 * than its slots, the weights prove nothing. Weights are exact, scaled by 2^64 and rounded down (a lower weight still
 * proves what it proves). Each weighing costs one walk of the graph. The same weights prove it of a careful pass part way
 * ({@link #rules(RecipePass, int)}), so a careful attempt that cannot succeed ends there.
 */
final class RecipeBound {
    private static final int SCALE = 64;
    private final RecipeRun run;
    private final RecipeLedger stock;
    private final BitSet lacking;
    private final ObjectArrayList<Weighing> weighings = new ObjectArrayList<>();
    /** The next weighing: -1 every short leaf together, a leaf alone, {@link Integer#MAX_VALUE} none left. */
    private int next;

    /** The amount's cost and the stock's worth under one weighing of the leaves, and every key's weight. */
    private record Weighing(BigInteger cost, BigInteger worth, BigInteger[] weights) {
        boolean rules(BigInteger amount) {
            return amount.multiply(cost).compareTo(worth) > 0;
        }

        /**
         * Whether the demand {@code pass} holds for the nodes from position {@code from} on costs more than their
         * stock and pools are worth: what is left to visit then cannot be met, whatever the pass chooses there.
         */
        boolean rules(RecipePass pass, int from) {
            RecipeGraph graph = pass.run().graph();
            BigInteger over = BigInteger.ZERO;
            for (int at = from; at < graph.size(); at++) {
                int node = graph.order()[at];
                if (weights[node].signum() > 0) {
                    BigInteger open = pass.table().get(RecipeTable.DEMAND, node)
                            .subtract(pass.ledger().left(graph.nodes().key(node)))
                            .subtract(pass.table().get(RecipeTable.POOL, node));
                    over = over.add(weights[node].multiply(open));
                }
            }
            return over.signum() > 0;
        }
    }

    /** The bound of {@code run} on the stock of {@code stock}, weighing the leaves {@code greedy} ran short of. */
    RecipeBound(RecipeRun run, RecipeLedger stock, RecipePass greedy) {
        this.run = run;
        this.stock = stock;
        this.lacking = lacking(run.graph().nodes(), greedy);
        this.next = lacking.isEmpty() ? Integer.MAX_VALUE : -1;
    }

    private static BitSet lacking(RecipeNodes nodes, RecipePass greedy) {
        BitSet lacking = new BitSet();
        for (int node = 0; node < nodes.size(); node++) {
            if (nodes.kind(node) == RecipeNodes.LEAF && greedy.table().get(RecipeTable.LACK, node).signum() > 0) {
                lacking.set(node);
            }
        }
        return lacking;
    }

    /** Whether no plan of {@code amount} can have nothing missing (every short leaf together first, then alone). */
    boolean rules(BigInteger amount) throws PlanCancelled {
        return weighed(amount) || weighNext(amount);
    }

    private boolean weighed(BigInteger amount) {
        for (Weighing weighing : weighings) {
            if (weighing.rules(amount)) {
                return true;
            }
        }
        return false;
    }

    private boolean weighNext(BigInteger amount) throws PlanCancelled {
        while (next != Integer.MAX_VALUE) {
            Weighing weighing = weighing(advance());
            if (weighing != null && weighings.add(weighing) && weighing.rules(amount)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code pass}, visited up to position {@code from}, cannot go on with nothing missing: under a weighing
     * made so far, the demand it holds for the nodes left costs more than they can take. The same proof as
     * {@link #rules(BigInteger)}, on what is left: every craft still to come costs at least its key's weight. Substitutes
     * a slot may still give back ({@link RecipeReclaims}) would add to the stock, so a pass holding any proves nothing.
     */
    boolean rules(RecipePass pass, int from) {
        if (!pass.reclaims().none()) {
            return false;
        }
        for (Weighing weighing : weighings) {
            if (weighing.rules(pass, from)) {
                return true;
            }
        }
        return false;
    }

    /** The weighing to make now; moves on to the one after it. */
    private int advance() {
        int now = next;
        int after = lacking.cardinality() > 1 ? lacking.nextSetBit(now + 1) : -1;
        next = after < 0 ? Integer.MAX_VALUE : after;
        return now;
    }

    /**
     * The weights of every key with the short leaves ({@code only} -1) or leaf {@code only} weighing one (scaled) each,
     * or null where they prove nothing.
     */
    private Weighing weighing(int only) throws PlanCancelled {
        RecipeGraph graph = run.graph();
        BigInteger[] weight = new BigInteger[graph.size()];
        BigInteger worth = BigInteger.ZERO;
        int[] order = graph.order();
        for (int at = order.length - 1; at >= 0; at--) {
            run.step();
            int node = order[at];
            weight[node] = weight(node, weight, only);
            if (weight[node] == null) {
                return null;
            }
            if (node != 0) {
                worth = worth.add(weight[node].multiply(stock.left(graph.nodes().key(node))));
            }
        }
        return weight[0].signum() > 0 ? new Weighing(weight[0], worth, weight) : null;
    }

    private BigInteger weight(int node, BigInteger[] weight, int only) {
        if (run.graph().nodes().kind(node) != RecipeNodes.CRAFT) {
            boolean weighed = only < 0 ? lacking.get(node) : node == only;
            return weighed ? BigInteger.ONE.shiftLeft(SCALE) : BigInteger.ZERO;
        }
        BigInteger least = least(node, weight);
        return least == null || least.signum() >= 0 ? least : BigInteger.ZERO;
    }

    /** The least cost of {@code node}'s usable patterns (-1 for none), or null where one proves nothing. */
    private BigInteger least(int node, BigInteger[] weight) {
        RecipeGraph graph = run.graph();
        BigInteger least = BigInteger.ONE.negate();
        for (int proc = graph.nodes().procFrom().getInt(node); proc < graph.nodes().procTo().getInt(node); proc++) {
            least = graph.procs().usable(proc) ? lower(least, cost(proc, weight)) : least;
            if (least == null) {
                return null;
            }
        }
        return least;
    }

    /** The lower of {@code least} (-1 for none yet) and {@code cost}, null when {@code cost} proves nothing. */
    private static BigInteger lower(BigInteger least, BigInteger cost) {
        if (cost == null) {
            return null;
        }
        return least.signum() < 0 ? cost : least.min(cost);
    }

    /** What one item of {@code proc}'s key costs by it, or null where its byproducts make the weights prove nothing. */
    private BigInteger cost(int proc, BigInteger[] weight) {
        RecipeGraph graph = run.graph();
        BigInteger slots = BigInteger.ZERO;
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            slots = slots.add(slot(edge, weight));
        }
        BigInteger given = given(proc, weight);
        if (given == null || given.compareTo(slots) > 0) {
            return null;
        }
        return slots.subtract(given).divide(graph.net(proc));
    }

    /** What one craft's slot {@code edge} costs: its key's weight per item, 0 for a slot back or with substitutes. */
    private BigInteger slot(int edge, BigInteger[] weight) {
        RecipeEdges edges = run.graph().edges();
        int target = edges.target(edge);
        if (!edges.forward(edge) || target < 0 || !run.plain(edge, stock)) {
            return BigInteger.ZERO;
        }
        return BigInteger.valueOf(edges.units(edge)).multiply(BigInteger.valueOf(edges.template(edge)))
                .multiply(weight[target]);
    }

    /** What {@code proc}'s byproducts are worth per craft, or null where one goes to a key not below it. */
    private BigInteger given(int proc, BigInteger[] weight) {
        RecipeGraph graph = run.graph();
        RecipeByproducts gifts = graph.gifts();
        int owner = graph.position()[graph.procs().owner(proc)];
        BigInteger worth = BigInteger.ZERO;
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            int target = gifts.target(gift);
            if (graph.position()[target] <= owner) {
                return null;
            }
            worth = worth.add(BigInteger.valueOf(gifts.amount(gift)).multiply(weight[target]));
        }
        return worth;
    }
}
