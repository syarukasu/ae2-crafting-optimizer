package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import java.util.Arrays;

/**
 * How AE2's crafting CPU deals one task's copies over the providers of its pattern ({@link TaskDispatch}): one copy
 * per provider per sweep, from the provider its cycle stands at, a provider that refuses passed over, so copy
 * {@code j} goes to rank {@code j mod m} among the {@code m} providers still taking copies ({@link RoundRobinShares}).
 * What a provider takes is learned by pushing to it: one that takes less than it was given is at its limit and leaves
 * the deal from there, as AE2's sweeps pass over a provider that refuses (full, or busy with a remainder). The plan is
 * the deal under the limits learned so far, by offset from the cursor; a new limit only moves copies from that
 * provider to the ones after it in the deal, so no provider is ever planned below what it was given.
 */
final class ProviderRounds {
    private static final long UNKNOWN = -1L;
    private long[] given = new long[0];
    private long[] limits = new long[0];
    private long[] planned = new long[0];
    private int count;
    private long dealt;
    /** The offset of the provider the deal's last copy goes to, -1 for none. */
    private int lastCopy;

    /** A dispatch over {@code providers} providers begins: nothing given, no limit known. */
    void begin(int providers) {
        if (given.length < providers) {
            int size = Math.max(providers, given.length * 2);
            given = new long[size];
            limits = new long[size];
            planned = new long[size];
        }
        count = providers;
        dealt = 0L;
        Arrays.fill(given, 0, count, 0L);
        Arrays.fill(limits, 0, count, UNKNOWN);
    }

    /** The copies the providers took so far. */
    long dealt() {
        return dealt;
    }

    /**
     * Puts the task's cursor where AE2's cycle stands after the deal of {@code total}: after the provider of the last
     * copy when every copy went (its sweep stopped there), else where it was (its last sweeps went the whole way
     * round). Whether the providers took less than {@code total}.
     */
    boolean settle(TaskState task, long total) {
        if (dealt == total) {
            task.advanceCursor(lastCopy + 1L, count);
        }
        return dealt < total;
    }

    /** The sweeps over the providers AE2 makes for the copies dealt. */
    long sweeps() {
        long most = 0L;
        for (int offset = 0; offset < count; offset++) {
            most = Math.max(most, given[offset]);
        }
        return most;
    }

    /** Whether the last copy went to a provider before the last of its sweep. */
    boolean endsAmid() {
        return lastCopy + 1 < count;
    }

    /** What the provider at {@code offset} is still to be given under the last {@link #plan}. */
    long need(int offset) {
        return Math.max(0L, planned[offset] - given[offset]);
    }

    /**
     * The provider at {@code offset} took {@code got} of {@code need} (-1: it was passed over without a push); whether
     * that set its limit.
     */
    boolean took(int offset, long got, long need) {
        if (got > 0L) {
            given[offset] += got;
            dealt += got;
        }
        if (got >= need) {
            return false;
        }
        limits[offset] = given[offset];
        return true;
    }

    /** Deals {@code total} copies under the limits known, in rounds cut where the first provider meets its limit. */
    void plan(long total) {
        Arrays.fill(planned, 0, count, 0L);
        lastCopy = -1;
        long left = total;
        int from = 0;
        int members = members();
        while (left > 0L && members > 0) {
            long copies = pass(from, left, members);
            from = deal(from, copies, members);
            left -= copies;
            members = members();
        }
    }

    private boolean open(int offset) {
        return limits[offset] < 0L || planned[offset] < limits[offset];
    }

    private int members() {
        int members = 0;
        for (int offset = 0; offset < count; offset++) {
            members += open(offset) ? 1 : 0;
        }
        return members;
    }

    /** The copies dealt from {@code from} before the first provider at its limit is offered one more. */
    private long pass(int from, long left, int members) {
        long copies = left;
        int offset = from;
        for (int rank = 0; rank < members; rank++) {
            offset = openFrom(offset);
            long room = limits[offset] < 0L ? Long.MAX_VALUE : limits[offset] - planned[offset];
            if (room < RoundRobinShares.shares(left, rank, members)) {
                copies = Math.min(copies, RoundRobinShares.firstMiss(room, rank, members));
            }
            offset = (offset + 1) % count;
        }
        return copies;
    }

    /** Gives each provider in the deal its share of {@code copies}; the offset the next copy is offered to. */
    private int deal(int from, long copies, int members) {
        int next = from;
        int offset = from;
        for (int rank = 0; rank < members; rank++) {
            offset = openFrom(offset);
            if (rank == copies % members) {
                next = offset;
            }
            if (rank == (copies - 1L) % members) {
                lastCopy = offset;
            }
            planned[offset] += RoundRobinShares.shares(copies, rank, members);
            offset = (offset + 1) % count;
        }
        return next;
    }

    private int openFrom(int offset) {
        int found = offset;
        while (!open(found)) {
            found = (found + 1) % count;
        }
        return found;
    }
}
