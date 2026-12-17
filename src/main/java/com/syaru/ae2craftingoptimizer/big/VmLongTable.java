package com.syaru.ae2craftingoptimizer.big;

import java.util.Arrays;

/** {@link VmTable} in longs, reused by every attempt of one plan (the zero-allocation fast path). */
record VmLongTable(long[] demand, long[] taken, long[] rest, long[] crafts, long[] requests, long[] minimum) {
    static VmLongTable of(int size) {
        return new VmLongTable(new long[size], new long[size], new long[size], new long[size], new long[size],
                new long[size]);
    }

    void clear() {
        Arrays.fill(demand, 0);
        Arrays.fill(taken, 0);
        Arrays.fill(rest, 0);
        Arrays.fill(crafts, 0);
        Arrays.fill(requests, 0);
        Arrays.fill(minimum, Long.MAX_VALUE);
    }

    static long ceilDiv(long a, long b) {
        return a / b + (a % b == 0 ? 0 : 1);
    }
}
