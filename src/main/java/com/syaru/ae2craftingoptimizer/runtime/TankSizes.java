package com.syaru.ae2craftingoptimizer.runtime;

import java.util.Arrays;

/**
 * What one push learned of each target's space for a key type whose keys share it ({@link CopyInputs#measured}),
 * by target index and the type's first key: {@link #UNKNOWN} for tanks, or 0 for one shared budget (also while nothing
 * was measured).
 */
final class TankSizes {
    /** Tanks (or any space other than one shared budget): one copy at a time. */
    static final long UNKNOWN = -1L;
    private long[] sizes = new long[0];
    private int keys;

    /** A new push of copies of {@code keyCount} keys: nothing measured yet. */
    void reset(int keyCount) {
        keys = keyCount;
        Arrays.fill(sizes, 0L);
    }

    /**
     * Records what one copy showed on {@code target} for the type led by key {@code leader}: {@link #UNKNOWN} wins over
     * a shared budget (0).
     */
    void record(int target, int leader, long size) {
        int at = target * keys + leader;
        if (at >= sizes.length) {
            sizes = Arrays.copyOf(sizes, Math.max(at + 1, sizes.length * 2));
        }
        sizes[at] = Math.min(sizes[at], size);
    }

    /** What was learned on {@code target} for the type led by key {@code leader}: UNKNOWN or 0. */
    long size(int target, int leader) {
        int at = target * keys + leader;
        return at < sizes.length ? sizes[at] : 0L;
    }
}
