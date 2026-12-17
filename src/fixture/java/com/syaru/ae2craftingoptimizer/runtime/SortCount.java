package com.syaru.ae2craftingoptimizer.runtime;

import java.util.HashMap;
import java.util.Map;

/** Counts the sorts of AE2's provider indexes the sort-once fixture loads, by tag; called from their bytecode. */
public final class SortCount {
    private static final Map<String, long[]> SORTS = new HashMap<>();

    private SortCount() {
    }

    public static void sorted(String tag) {
        SORTS.computeIfAbsent(tag, t -> new long[1])[0]++;
    }

    static long of(String tag) {
        return SORTS.computeIfAbsent(tag, t -> new long[1])[0];
    }
}
