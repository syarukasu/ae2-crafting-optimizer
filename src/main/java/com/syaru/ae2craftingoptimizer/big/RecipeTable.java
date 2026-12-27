package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * The amounts of one recipe pass: per node the demand requested of it ({@link #DEMAND}), its pool ({@link #POOL}: the
 * products of crafts given to its key, and once it is visited the surplus of its own crafts), what loops give it back
 * ({@link #LOOP}: products of crafts that need the key below them, {@link RecipeSupply}) and the part of its demand
 * those may not meet ({@link #FLOOR}: the seeds of the loops, {@link RecipeSeeds}), what of its demand loops met
 * ({@link #LOOPED}, checked by {@link RecipeLoops}), and what it lacked ({@link #LACK}: missing for a leaf, emitted
 * for an emitter); per process its crafts ({@link #CRAFTS}), kept in one array per kind. What crafts ask of a tool is kept in
 * uses until its node is visited, so that crafts of several patterns wear the same one ({@link #wear}). Absent reads as
 * zero. A table knows whether a leaf lacks anything yet ({@link #lacks}; an emitter's lack is emitted, not missing).
 */
final class RecipeTable {
    static final int DEMAND = 0;
    static final int POOL = 1;
    static final int FLOOR = 2;
    static final int LACK = 3;
    static final int CRAFTS = 4;
    static final int LOOP = 5;
    static final int LOOPED = 6;
    static final int KINDS = 7;
    private final RecipeGraph.Nodes nodes;
    private final BigInteger[][] values = new BigInteger[KINDS][];
    /**
     * The uses asked of each node's tool that are not in its demand yet, or, once they are, what its tools have left; and how
     * many one of it lasts.
     */
    private final BigInteger[] uses;
    private final long[] lasts;
    private boolean lacks;

    RecipeTable(RecipeGraph graph) {
        this.nodes = graph.nodes();
        this.uses = new BigInteger[graph.size()];
        this.lasts = new long[graph.size()];
        for (int kind = 0; kind < KINDS; kind++) {
            values[kind] = new BigInteger[kind == CRAFTS ? graph.procs().size() : graph.size()];
        }
    }

    BigInteger get(int kind, int index) {
        return get(values[kind], index);
    }

    void set(int kind, int index, BigInteger value) {
        lacks |= kind == LACK && value.signum() > 0 && nodes.kind(index) != RecipeGraph.Nodes.EMIT;
        values[kind][index] = value;
    }

    /** Whether a leaf lacks anything. */
    boolean lacks() {
        return lacks;
    }

    void add(int kind, int index, BigInteger amount) {
        if (amount.signum() > 0) {
            set(kind, index, get(kind, index).add(amount));
        }
    }

    /**
     * Asks {@code units} uses of {@code node}'s tool, one of which lasts {@code each}; where it lasts another number in
     * another pattern asked before, whole tools of its own.
     */
    void wear(int node, BigInteger units, long each) {
        if (units.signum() > 0 && (lasts[node] == 0 || lasts[node] == each)) {
            lasts[node] = each;
            add(uses, node, units);
        } else {
            add(DEMAND, node, Exact.ceilDiv(units, BigInteger.valueOf(each)));
        }
    }

    /**
     * The demand of {@code node}, every craft that asks it counted: the tools for the uses asked are in it now, but for what is
     * left in those that slots took of it from {@code ledger} for another key.
     */
    BigInteger demand(int node, RecipeLedger ledger) {
        if (uses[node] != null) {
            BigInteger each = BigInteger.valueOf(lasts[node]);
            BigInteger met = ledger.spare(nodes.key(node), each, uses[node]);
            BigInteger tools = Exact.ceilDiv(uses[node].subtract(met), each);
            add(DEMAND, node, tools);
            uses[node] = tools.multiply(each).add(met).subtract(uses[node]);
        }
        return get(DEMAND, node);
    }

    /**
     * Lets {@code ledger}'s later slots use up the tools {@code node}'s demand took whole from the stock, visited by now
     * ({@link #demand}).
     */
    void spare(int node, RecipeLedger ledger) {
        if (uses[node] != null) {
            ledger.spared(nodes.key(node), BigInteger.valueOf(lasts[node]), uses[node]);
        }
    }

    /**
     * Meets up to {@code need} of the node's demand from what loops give back, after {@code met} came from its pool and
     * the stock, its floor (the loops' seeds) left to those; what it used, counted as {@link #LOOPED}.
     */
    BigInteger fromLoop(int node, BigInteger need, BigInteger met) {
        BigInteger used = take(LOOP, node, need.subtract(get(FLOOR, node).max(met)).max(BigInteger.ZERO));
        add(LOOPED, node, used);
        return used;
    }

    /** Takes up to {@code max} of the node's pool; what it took. */
    BigInteger take(int node, BigInteger max) {
        return take(POOL, node, max);
    }

    private BigInteger take(int kind, int node, BigInteger max) {
        BigInteger have = get(kind, node);
        BigInteger used = have.min(max);
        if (used.signum() > 0) {
            set(kind, node, have.subtract(used));
        }
        return used;
    }

    /** {@code values[index]}, null read as zero. */
    static BigInteger get(BigInteger[] values, int index) {
        BigInteger value = values[index];
        return value == null ? BigInteger.ZERO : value;
    }

    /** Adds a positive {@code amount} to {@code values[index]}. */
    static void add(BigInteger[] values, int index, BigInteger amount) {
        if (amount.signum() > 0) {
            values[index] = get(values, index).add(amount);
        }
    }
}
