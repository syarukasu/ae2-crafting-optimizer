package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.Arrays;

/**
 * The per-node results of a VM pass, exact: total demand in items, items taken from stock, items left
 * after the stock step (crafted, emitted or missing), crafts, and an upper bound of the node's requests
 * in AE2's tree.
 */
record VmTable(BigInteger[] demand, BigInteger[] taken, BigInteger[] rest, BigInteger[] crafts,
        BigInteger[] requests) {
    static VmTable of(int size) {
        return new VmTable(new BigInteger[size], new BigInteger[size], new BigInteger[size], new BigInteger[size],
                new BigInteger[size]);
    }

    void clear() {
        Arrays.fill(demand, null);
        Arrays.fill(taken, null);
        Arrays.fill(rest, null);
        Arrays.fill(crafts, null);
        Arrays.fill(requests, null);
    }

    boolean requested(int node) {
        return demand[node] != null && demand[node].signum() > 0;
    }

    static BigInteger plus(BigInteger sum, BigInteger value) {
        return sum == null ? value : sum.add(value);
    }

    /** {@code ceil(a / b)} for positive {@code b}. */
    static BigInteger ceilDiv(BigInteger a, BigInteger b) {
        BigInteger[] parts = a.divideAndRemainder(b);
        return parts[1].signum() > 0 ? parts[0].add(BigInteger.ONE) : parts[0];
    }
}
