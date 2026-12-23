package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.BitSet;

/**
 * How scarce each key's own stock has proved ({@link RecipeMix}): what the stock left of it, and how many times its
 * stock the plans so far needed of it (a leaf's demand, a key's back slots, {@link RecipeFlow}), added up (each plan's
 * part clipped at {@value #CLIP} times, so one plan that wants far more than there is weighs as much as a few that want
 * a little more). A key weighs only once a plan needed more of it than the stock holds (or the greedy pass ran short
 * of it): a key no plan runs short of costs nothing, so a key whose patterns differ only in leaves that suffice keeps
 * its first pattern. A weighed key costs {@code e^(STEP * taken) / stock} per item, scaled so the scarcest costs one
 * per its stock. An order too large for floating point counts everything a power of two down ({@link #shift}).
 */
final class RecipeScarcity {
    private static final double STEP = 0.5;
    private static final double CLIP = 4;
    private static final double NONE = 1e6;
    private static final int BITS = 960;
    private final RecipeGraph.Nodes nodes;
    private final double[] left;
    private final double[] taken;
    private final BitSet weighed;
    private final BitSet spent = new BitSet();
    private final int shift;

    /**
     * The scarcity of the stock {@code left} (counted as {@link #count} counts), the keys {@code weighed} weighing from
     * the start; every count is taken {@code shift} bits down.
     */
    RecipeScarcity(RecipeGraph.Nodes nodes, double[] left, BitSet weighed, int shift) {
        this.nodes = nodes;
        this.shift = shift;
        this.left = left;
        this.taken = new double[left.length];
        this.weighed = weighed;
    }

    /**
     * The bits every count of an order of {@code amount} is taken down in floating point, so the largest stays finite:
     * none up to 2^{@value #BITS}, else what is above it (every count by the same power of two, so shares and ratios
     * stay as they are).
     */
    static int shift(BigInteger amount) {
        return Math.max(0, amount.bitLength() - BITS);
    }

    /** {@code value} as the mix counts it: {@link #shift} bits down, in floating point. */
    double count(BigInteger value) {
        return count(value, shift);
    }

    /** {@code value} taken {@code shift} bits down, in floating point. */
    static double count(BigInteger value, int shift) {
        return (shift == 0 ? value : value.shiftRight(shift)).doubleValue();
    }

    /** The scale every weight is taken off: the most any weighed leaf has added up. */
    double top() {
        double top = 0;
        for (int node = weighed.nextSetBit(0); node >= 0; node = weighed.nextSetBit(node + 1)) {
            top = Math.max(top, STEP * taken[node]);
        }
        return top;
    }

    /** What one item of leaf {@code node} costs now, {@code top} from {@link #top}. */
    double weight(int node, double top) {
        if (!weighed.get(node) || left[node] == Double.POSITIVE_INFINITY) {
            return 0;
        }
        return Math.exp(STEP * taken[node] - top) / Math.max(left[node], 1);
    }

    /**
     * Adds what a plan took of each key's stock: a leaf's demand, a key's demand where it has stock (what it does not
     * take there is crafted), and its back slots and seeds; a key it wanted more of than the stock holds weighs.
     */
    void learn(RecipeFlow.Need need) {
        for (int node = 0; node < left.length; node++) {
            double took = took(need, node);
            if (took > 0 && nodes.kind(node) != RecipeGraph.Nodes.EMIT) {
                double times = took / Math.max(left[node], 1);
                taken[node] += Math.min(CLIP, times);
                weighed.set(node, weighed.get(node) || times > 1);
            }
        }
        spend(need);
    }

    /** What {@code need} took of {@code node}'s stock, or wanted of it beyond (crafting the rest). */
    private double took(RecipeFlow.Need need, int node) {
        return left[node] > 0 ? need.demand()[node] + need.back()[node] : need.alone(nodes, node);
    }

    /**
     * How many times its stock each key is needed at {@code use} (a key with no stock needed at all: a million times
     * what it is needed, so a mix moves off it first).
     */
    double[] loads(double[] use) {
        double[] loads = new double[left.length];
        for (int node = 0; node < left.length; node++) {
            boolean counts = use[node] > 0 && nodes.kind(node) != RecipeGraph.Nodes.EMIT;
            loads[node] = !counts ? 0 : left[node] > 0 ? use[node] / left[node] : use[node] * NONE;
        }
        return loads;
    }

    /**
     * Weighs every key by the master game's {@code weights} per share of its stock ({@link RecipeBorder}): one item of
     * a key costs its weight over its stock (a key with no stock: its weight a million times, as {@link #loads} counts
     * it), a key of weight zero nothing.
     */
    void weigh(double[] weights) {
        for (int node = 0; node < left.length; node++) {
            double per = left[node] > 0 ? weights[node] : weights[node] * NONE;
            taken[node] = per > 0 ? Math.log(per) / STEP : 0;
            weighed.set(node, per > 0);
        }
    }

    /**
     * The weights now per share of each key's stock, summing to one ({@link RecipeBorder}'s first weights, as
     * {@link #weigh} takes them): one item's weight times the stock.
     */
    double[] shares() {
        double top = top();
        double[] shares = new double[left.length];
        double total = 0;
        for (int node = 0; node < left.length; node++) {
            double item = weight(node, top);
            shares[node] = item * (left[node] > 0 ? left[node] : 1 / NONE);
            total += shares[node];
        }
        for (int node = 0; total > 0 && node < left.length; node++) {
            shares[node] /= total;
        }
        return shares;
    }

    /** Takes in which keys {@code need} wanted more of than their stock holds (so another item is crafted). */
    void spend(RecipeFlow.Need need) {
        for (int node = 0; node < left.length; node++) {
            spent.set(node, took(need, node) > left[node]);
        }
    }

    /** One item of {@code node} over its stock (at least one item): what a key a pass ran short of weighs. */
    double unit(int node) {
        return 1 / Math.max(left[node], 1);
    }

    /** {@code need} of {@code node}'s stock, counted up to {@value #CLIP} times the stock (at least one item). */
    double clip(int node, double need) {
        return Math.min(need, CLIP * Math.max(left[node], 1));
    }

    /** Whether the last plan wanted more of {@code node} than its stock holds (so another item is crafted). */
    boolean spent(int node) {
        return spent.get(node);
    }

    /** Weighs every key an exact pass ran short of ({@code table}) as one a plan wanted far more of than there is. */
    void learn(RecipeTable table) {
        for (int node = 0; node < left.length; node++) {
            if (nodes.kind(node) != RecipeGraph.Nodes.EMIT && table.get(RecipeTable.LACK, node).signum() > 0) {
                taken[node] += CLIP;
                weighed.set(node);
            }
        }
    }

    /** What one item of {@code node}'s stock costs now, infinite where it has none. */
    double stocked(int node, double top) {
        return left[node] > 0 ? weight(node, top) : Double.POSITIVE_INFINITY;
    }

    /** The most times its stock any key is needed by the plans whose needs add up to {@code use} over {@code plans}. */
    double load(double[] use, int plans) {
        double most = 0;
        for (int node = 0; node < left.length; node++) {
            if (use[node] > 0 && nodes.kind(node) != RecipeGraph.Nodes.EMIT) {
                most = Math.max(most, left[node] > 0 ? use[node] / plans / left[node] : Double.POSITIVE_INFINITY);
            }
        }
        return most;
    }

    /** What the stock every key can take is worth at {@code price} (the root's own key aside). */
    double worth(double[] price) {
        double worth = 0;
        for (int node = 1; node < left.length; node++) {
            worth += price[node] > 0 ? price[node] * left[node] : 0;
        }
        return worth;
    }
}
