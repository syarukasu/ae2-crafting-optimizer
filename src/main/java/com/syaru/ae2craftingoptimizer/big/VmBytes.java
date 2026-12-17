package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;

/**
 * A VM pass's crafting storage bytes, exact: 8 bytes per item (scaled by each key's amount per byte), one
 * per craft, and 8 per node of the plan. AE2 counts the nodes of its tree (one per path to a key) and sums
 * the bytes as a double in tree order; the VM counts each requested key of the DAG once, as the unified
 * engine stores it, and rounds the exact sum up. Only the byte count differs from AE2's tree planner: the
 * amounts of the plan are AE2's.
 */
final class VmBytes {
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

    /** {@code value} as AE2 casts a byte count to a long: saturated at {@link Long#MAX_VALUE}. */
    static long saturated(BigInteger value) {
        return Guard.outside(value) ? Long.MAX_VALUE : value.longValue();
    }
}
