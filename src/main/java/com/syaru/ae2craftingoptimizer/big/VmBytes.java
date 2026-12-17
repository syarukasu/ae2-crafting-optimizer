package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * AE2's byte count for a VM pass. The exact count is a sum per key; AE2's own count is a double summed
 * request by request in tree order. That double is known without replaying the order when every term and
 * every partial sum is a whole number below 2^53 (then it is exact), or when the rounding error bound of
 * any summation order, {@code (terms + 8) * 2^-52} relative, leaves one possible {@code ceil}.
 */
final class VmBytes {
    /** AE2's count depends on the summation order: the plan is left to the tree planner. */
    static final long UNDECIDED = Long.MIN_VALUE;
    private static final BigInteger SCALE = BigInteger.TWO.pow(52);
    private static final BigInteger EXACT_LIMIT = BigInteger.TWO.pow(53);
    private static final BigInteger LONG_LIMIT = BigInteger.TWO.pow(63);
    private static final BigInteger EIGHT = BigInteger.valueOf(8);

    private VmBytes() {
    }

    /** The exact bytes of a pass: 8 per item and amount per byte, one per craft, plus {@code extraPlain}. */
    static BigBytes exact(VmPass pass, BigInteger extraPlain) {
        BigBytes bytes = new BigBytes();
        DagNodes nodes = pass.dag().nodes();
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            if (pass.table().requested(node)) {
                bytes.addNumerator(nodes.perByte()[node], pass.table().demand()[node].multiply(EIGHT));
            }
        }
        bytes.addExactPlain(VmTotals.crafts(pass).add(extraPlain));
        return bytes;
    }

    /** Whether every byte term of the pass is a whole number below 2^53. */
    static boolean integral(VmPass pass) {
        DagNodes nodes = pass.dag().nodes();
        for (int node = pass.root(); node < pass.dag().size(); node++) {
            if (pass.table().requested(node) && !integral(pass, nodes, node)) {
                return false;
            }
        }
        return true;
    }

    private static boolean integral(VmPass pass, DagNodes nodes, int node) {
        BigInteger demand = pass.table().demand()[node];
        boolean whole = node == pass.root()
                ? demand.multiply(EIGHT).mod(BigInteger.valueOf(nodes.perByte()[node])).signum() == 0
                : nodes.is(node, DagNodes.INTEGRAL);
        return whole && demand.compareTo(EXACT_LIMIT) < 0;
    }

    /** AE2's {@code (long) Math.ceil(bytes)}, or {@link #UNDECIDED}. */
    static long ae2(BigBytes bytes, BigInteger terms, boolean integral) {
        BigInteger[] value = bytes.rational();
        BigInteger[] whole = value[0].divideAndRemainder(value[1]);
        if (integral && whole[1].signum() == 0 && whole[0].compareTo(EXACT_LIMIT) < 0) {
            return whole[0].longValue();
        }
        return bounded(value, terms.add(EIGHT));
    }

    /** The count every summation order rounds to, when the error bound leaves only one. */
    private static long bounded(BigInteger[] value, BigInteger margin) {
        if (margin.bitLength() > 50) {
            return UNDECIDED;
        }
        BigInteger denominator = value[1].multiply(SCALE);
        BigInteger low = VmTable.ceilDiv(value[0].multiply(SCALE.subtract(margin)), denominator);
        BigInteger high = VmTable.ceilDiv(value[0].multiply(SCALE.add(margin)), denominator);
        if (low.compareTo(LONG_LIMIT) >= 0) {
            return Long.MAX_VALUE;
        }
        return low.equals(high) && high.compareTo(EXACT_LIMIT) <= 0 ? high.longValue() : UNDECIDED;
    }
}
