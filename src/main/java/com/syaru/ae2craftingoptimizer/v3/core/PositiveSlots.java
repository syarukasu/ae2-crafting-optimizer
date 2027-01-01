package com.syaru.ae2craftingoptimizer.v3.core;

import java.util.Arrays;

/** Which slots of a count table are positive, a bit each by id, and how many. */
final class PositiveSlots {
    private long[] bits = new long[1];
    private int count;

    int count() {
        return this.count;
    }

    /** Slot {@code id} turned positive, or zero. */
    void turned(final int id, final boolean positive) {
        final int word = id >>> 6;
        if (word >= this.bits.length) {
            this.bits = Arrays.copyOf(this.bits, Math.max(word + 1, this.bits.length * 2));
        }
        this.bits[word] ^= 1L << id;
        this.count += positive ? 1 : -1;
    }

    /** The first positive slot from {@code from} on, or -1. */
    int from(final int from) {
        int word = from >>> 6;
        long left = word < this.bits.length ? this.bits[word] & -1L << from : 0L;
        while (left == 0L && ++word < this.bits.length) {
            left = this.bits[word];
        }
        return left == 0L ? -1 : (word << 6) + Long.numberOfTrailingZeros(left);
    }
}
