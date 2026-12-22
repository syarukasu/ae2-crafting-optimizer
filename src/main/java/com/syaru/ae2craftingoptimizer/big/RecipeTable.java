package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * The amounts of one recipe pass: per node the demand requested of it, the byproducts given to it before it was
 * visited, the part of its demand byproducts may not meet (the seeds of the loops that give it back,
 * {@link RecipeSeeds}), and what it lacked (missing for a leaf, emitted for an emitter); per process its crafts. Null
 * reads as zero.
 */
record RecipeTable(BigInteger[] demand, BigInteger[] credit, BigInteger[] floor, BigInteger[] lack,
        BigInteger[] crafts) {
    static RecipeTable of(RecipeGraph graph) {
        int nodes = graph.size();
        return new RecipeTable(new BigInteger[nodes], new BigInteger[nodes], new BigInteger[nodes],
                new BigInteger[nodes], new BigInteger[graph.procs().size()]);
    }

    /** A copy a speculative pass may change without touching this one. */
    RecipeTable fork() {
        return new RecipeTable(demand.clone(), credit.clone(), floor.clone(), lack.clone(), crafts.clone());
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

    /** Uses up to {@code need} of the node's byproducts, its floor left to other sources; what it used. */
    BigInteger useCredit(int node, BigInteger need) {
        BigInteger have = get(credit, node);
        BigInteger used = have.min(need.subtract(get(floor, node)).max(BigInteger.ZERO));
        credit[node] = have.subtract(used);
        return used;
    }
}
