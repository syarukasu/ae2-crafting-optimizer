package com.syaru.ae2craftingoptimizer.runtime.ledger;

import java.util.Arrays;

/**
 * The local ids of {@link LedgerTotals} whose true sums changed and whose published values are still to be written
 * and notified. A pull by another grid's storage bus ({@link FlatNetworkLedger#pull}) brings the totals up to date but
 * leaves the cached inventory and the watchers to the grid's own next update, as AE2 notifies a grid's watchers only
 * in that grid's own {@code updateCachedStacks}: the ids it drained are carried, each once, until that update writes
 * and notifies them. A mark per local id keeps an id carried twice in the list once.
 */
final class DrainedIds {
    private int[] ids = new int[64];
    private int count;
    /** The prefix of {@link #ids} carried over from pulls, each id marked. */
    private int carried;
    private long[] marks = new long[1];

    /** A drain begins after the carried ids; returns where its own ids start. */
    int start() {
        count = carried;
        return carried;
    }

    /** Adds {@code id}, drained now. */
    void add(int id) {
        if (count == ids.length) {
            ids = Arrays.copyOf(ids, count * 2);
        }
        ids[count++] = id;
    }

    int size() {
        return count;
    }

    int get(int at) {
        return ids[at];
    }

    void set(int at, int id) {
        ids[at] = id;
    }

    /** Keeps the ids drained from {@code from} on that are not carried yet, each once, and marks them. */
    void keepNew(int from) {
        int kept = from;
        for (int at = from; at < count; at++) {
            int id = ids[at];
            if (!marked(id)) {
                mark(id, true);
                ids[kept++] = id;
            }
        }
        count = kept;
    }

    /** The ids drained so far stay for the grid's own next update. */
    void carry() {
        carried = count;
    }

    /** The grid's own update takes every id: none stays carried or marked. */
    void release() {
        for (int at = 0; at < count; at++) {
            mark(ids[at], false);
        }
        carried = 0;
    }

    /** The totals start from scratch: nothing is carried. */
    void clear() {
        Arrays.fill(marks, 0L);
        carried = 0;
        count = 0;
    }

    private boolean marked(int id) {
        int word = id >>> 6;
        return word < marks.length && (marks[word] & 1L << id) != 0L;
    }

    private void mark(int id, boolean on) {
        int word = id >>> 6;
        if (word >= marks.length) {
            marks = Arrays.copyOf(marks, Math.max(word + 1, marks.length * 2));
        }
        marks[word] = on ? marks[word] | 1L << id : marks[word] & ~(1L << id);
    }
}
