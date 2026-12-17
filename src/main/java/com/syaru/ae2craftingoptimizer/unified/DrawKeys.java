package com.syaru.ae2craftingoptimizer.unified;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.Arrays;

/**
 * Candidate order is fixed per pattern and job. Slot boundaries and key IDs are contiguous.
 * Only keys shared by more than one slot need a claim. Keep their first row as the local index
 * instead of hashing server-wide IDs on every attempted draw.
 */
final class DrawKeys {
    private static final int[] DISTINCT = new int[0];
    private final int[] offsets;
    private final int[] ids;
    private final int[] first;
    private final long[] claims;

    DrawKeys(int[] boundaries, int[] candidates) {
        offsets = boundaries;
        ids = candidates;
        first = sharedRows(ids);
        claims = first.length == 0 ? null : new long[ids.length];
    }

    private static int[] sharedRows(int[] ids) {
        if (ids.length < 2) {
            return DISTINCT;
        }
        Int2IntOpenHashMap rows = new Int2IntOpenHashMap(ids.length);
        rows.defaultReturnValue(-1);
        int[] index = new int[ids.length];
        boolean shared = false;
        for (int i = 0; i < ids.length; i++) {
            int old = rows.putIfAbsent(ids[i], i);
            index[i] = old < 0 ? i : old;
            shared |= old >= 0;
        }
        return shared ? index : DISTINCT;
    }

    int start(int slot) {
        return offsets[slot];
    }

    int id(int row) {
        return ids[row];
    }

    void begin() {
        if (claims != null) {
            Arrays.fill(claims, 0L);
        }
    }

    long claimed(int row) {
        return claims == null ? 0L : claims[first[row]];
    }

    void claim(int row, long count) {
        if (claims != null) {
            claims[first[row]] += count;
        }
    }
}
