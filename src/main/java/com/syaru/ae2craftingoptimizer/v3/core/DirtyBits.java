package com.syaru.ae2craftingoptimizer.v3.core;

import java.util.Arrays;
import java.util.function.IntConsumer;

/** One dirty bit per slot of a {@link BigCountTable}, drained in ascending id order with TZCNT. */
final class DirtyBits {
    private long[] words;

    DirtyBits(final int slots) {
        this.words = new long[words(slots)];
    }

    void set(final int id) {
        final int word = id >>> 6;
        if (word >= this.words.length) {
            this.words = Arrays.copyOf(this.words, Math.max(word + 1, this.words.length * 2));
        }
        this.words[word] |= 1L << id;
    }

    int drain(final IntConsumer consumer) {
        int count = 0;
        for (int word = 0; word < this.words.length; word++) {
            long bits = this.words[word];
            this.words[word] = 0L;
            while (bits != 0L) {
                consumer.accept(word << 6 | Long.numberOfTrailingZeros(bits));
                count++;
                bits &= bits - 1L;
            }
        }
        return count;
    }

    private static int words(final int slots) {
        return (slots + 63) >>> 6;
    }
}
