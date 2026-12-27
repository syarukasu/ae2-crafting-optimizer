package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * A proof that no choice between patterns plans an amount with nothing missing ({@link RecipeVm}). It weighs leaves
 * (the leaves the greedy pass ran short of, or the weights a mix's round found, {@link RecipeMix}) and gives every key
 * the least weight of leaves one item of it can cost: per pattern, what its slots cost over what a craft makes net, its
 * byproducts' worth taken off, the cheapest usable pattern counting, rounded down. Then every plan with nothing missing
 * has the amount's cost at most the worth of the stock it can take, whatever it chooses: a craft never costs less than
 * its key's weight, a craft's surplus only meets its own key, a slot with substitutes, a slot that goes back and the
 * first craft's seed only add to what is taken. So an amount whose cost is more than the stock's worth cannot plan
 * without something missing. Where a pattern gives a byproduct to a key not below it, or its byproducts are worth more
 * than its slots, the weights prove nothing. Weights are exact integers and every division rounds down (a lower weight
 * still proves what it proves). Each weighing costs one walk of the graph.
 */
final class RecipeBound {
    private static final int SCALE = 64;
    private final RecipeRun run;
    private final RecipeLedger stock;
    private final BitSet lacking;
    private final ObjectArrayList<Weighing> weighings = new ObjectArrayList<>();
    private boolean together;

    /** The amount's cost and the stock's worth under one weighing of the leaves. */
    private record Weighing(BigInteger cost, BigInteger worth) {
        boolean rules(BigInteger amount) {
            return amount.multiply(cost).compareTo(worth) > 0;
        }
    }

    /** The bound of {@code run} on the stock of {@code stock}, first weighing the leaves {@code greedy} ran short of. */
    RecipeBound(RecipeRun run, RecipeLedger stock, RecipePass greedy) {
        this.run = run;
        this.stock = stock;
        this.lacking = lacking(run.graph().nodes(), greedy);
    }

    private static BitSet lacking(RecipeGraph.Nodes nodes, RecipePass greedy) {
        BitSet lacking = new BitSet();
        for (int node = 0; node < nodes.size(); node++) {
            if (nodes.kind(node) == RecipeGraph.Nodes.LEAF && greedy.table().get(RecipeTable.LACK, node).signum() > 0) {
                lacking.set(node);
            }
        }
        return lacking;
    }

    /**
     * Whether a weighing made so far proves no plan of {@code amount} can have nothing missing (the short leaves together
     * weighed first).
     */
    boolean rules(BigInteger amount) throws PlanCancelled {
        if (!together) {
            together = true;
            proves(leaves(), amount);
        }
        for (Weighing weighing : weighings) {
            if (weighing.rules(amount)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The most of {@code amount} the weighings made so far leave possible: below every amount they prove short (a
     * weighing whose cost is zero proves nothing).
     */
    BigInteger limit(BigInteger amount) {
        BigInteger limit = amount;
        for (Weighing weighing : weighings) {
            limit = weighing.cost().signum() > 0 ? limit.min(weighing.worth().divide(weighing.cost())) : limit;
        }
        return limit;
    }

    /** Whether the weighing of the leaves at {@code weights} proves {@code amount} short; it is kept where it does. */
    boolean proves(BigInteger[] weights, BigInteger amount) throws PlanCancelled {
        Weighing weighing = weighing(weights);
        return weighing != null && weighing.rules(amount) && weighings.add(weighing);
    }

    /** The short leaves' weights, one (scaled) each. */
    private BigInteger[] leaves() {
        BigInteger[] weights = new BigInteger[run.graph().size()];
        for (int node = lacking.nextSetBit(0); node >= 0; node = lacking.nextSetBit(node + 1)) {
            weights[node] = BigInteger.ONE.shiftLeft(SCALE);
        }
        return weights;
    }

    /**
     * The weights of every key with the leaves weighing {@code leaves} (null none), a key's own entry capping its weight
     * (the stock it has costing less than its patterns), or null where they prove nothing.
     */
    private Weighing weighing(BigInteger[] leaves) throws PlanCancelled {
        RecipeGraph graph = run.graph();
        BigInteger[] weight = new BigInteger[graph.size()];
        BigInteger worth = BigInteger.ZERO;
        int[] order = graph.order();
        for (int at = order.length - 1; at >= 0; at--) {
            run.step();
            int node = order[at];
            weight[node] = weight(node, weight, leaves);
            if (weight[node] == null) {
                return null;
            }
            if (node != 0) {
                worth = worth.add(weight[node].multiply(stock.left(graph.nodes().key(node))));
            }
        }
        return weight[0].signum() > 0 ? new Weighing(weight[0], worth) : null;
    }

    private BigInteger weight(int node, BigInteger[] weight, BigInteger[] leaves) {
        if (run.graph().nodes().kind(node) != RecipeGraph.Nodes.CRAFT) {
            return leaves[node] != null ? leaves[node] : BigInteger.ZERO;
        }
        BigInteger least = least(node, weight);
        return least == null ? null : capped(least.max(BigInteger.ZERO), leaves[node], least.signum() < 0);
    }

    /** {@code least} capped by {@code cap} (null: none), a key with no usable pattern weighing zero ({@code none}). */
    private static BigInteger capped(BigInteger least, BigInteger cap, boolean none) {
        if (none) {
            return BigInteger.ZERO;
        }
        return cap == null ? least : least.min(cap);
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
        RecipeGraph.Edges edges = run.graph().edges();
        int target = edges.target(edge);
        if (!edges.forward(edge) || target < 0 || !run.plain(edge, stock)) {
            return BigInteger.ZERO;
        }
        BigInteger units = BigInteger.valueOf(edges.units(edge)).multiply(weight[target]);
        long lasts = edges.lasts(edge);
        return lasts > 1 ? units.divide(BigInteger.valueOf(lasts)) : edges.items(edge, units);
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
