package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * The amounts of one recipe pass: per node the demand requested of it, its pool (the products of crafts given to its
 * key, and once it is visited the surplus of its own crafts), the part of its demand its pool may not meet before it is
 * visited (the seeds of the loops that give it back, {@link RecipeSeeds}), and what it lacked (missing for a leaf,
 * emitted for an emitter); per process its crafts. Null reads as zero.
 */
record RecipeTable(BigInteger[] demand, BigInteger[] pool, BigInteger[] floor, BigInteger[] lack,
        BigInteger[] crafts) {
    static RecipeTable of(RecipeGraph graph) {
        int nodes = graph.size();
        return new RecipeTable(new BigInteger[nodes], new BigInteger[nodes], new BigInteger[nodes],
                new BigInteger[nodes], new BigInteger[graph.procs().size()]);
    }

    /** A copy a speculative pass may change without touching this one. */
    RecipeTable fork() {
        return new RecipeTable(demand.clone(), pool.clone(), floor.clone(), lack.clone(), crafts.clone());
    }

    static BigInteger get(BigInteger[] values, int index) {
        BigInteger value = values[index];
        return value == null ? BigInteger.ZERO : value;
    }

    static void add(BigInteger[] values, int index, BigInteger amount) {
        if (amount.signum() > 0) {
            values[index] = get(values, index).add(amount);
        }
    }

    /** Meets up to {@code need} of the node's demand from its pool, its floor left to other sources; what it used. */
    BigInteger fromPool(int node, BigInteger need) {
        return take(node, need.subtract(get(floor, node)).max(BigInteger.ZERO).min(need));
    }

    /** Takes up to {@code max} of the node's pool; what it took. */
    BigInteger take(int node, BigInteger max) {
        BigInteger have = get(pool, node);
        BigInteger used = have.min(max);
        pool[node] = have.subtract(used);
        return used;
    }
}
