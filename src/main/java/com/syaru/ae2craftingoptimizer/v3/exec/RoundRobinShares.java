package com.syaru.ae2craftingoptimizer.v3.exec;

/**
 * The arithmetic of AE2's round robin, where copy {@code j} of a deal goes to the member at rank {@code j mod count}
 * counted from the member the deal starts at: AE2's pattern provider over its targets ({@code roundRobinIndex}), and
 * AE2's crafting CPU over the providers of a pattern ({@code CraftingProviderList}). A member that refuses a copy drops
 * out and the copy goes to the next one, so a deal is a run of whole rounds over the members still in, cut where the
 * first of them misses.
 */
public final class RoundRobinShares {
    private RoundRobinShares() {
    }

    /** Of {@code copies} copies dealt from rank 0 over {@code count} members, those of rank {@code rank}. */
    public static long shares(long copies, int rank, int count) {
        return copies > rank ? (copies - rank - 1L) / count + 1L : 0L;
    }

    /** The copy of the deal at which rank {@code rank}, taking {@code fits} copies, is first offered one more. */
    public static long firstMiss(long fits, int rank, int count) {
        return fits > (Long.MAX_VALUE - rank) / count ? Long.MAX_VALUE : fits * count + rank;
    }

    /**
     * The most copies dealt from rank 0 over {@code count} members after which rank {@code rank} still holds what it
     * was given when every rank up to it draws on its {@code room}: ranks {@code 0..rank} together get at most
     * {@code room}, or rank {@code rank} gets none. Members that may share one space (two targets of one storage) are
     * then never offered more than that space holds, whatever they share.
     */
    public static long sharedBound(long room, int rank, int count) {
        int ranks = rank + 1;
        long rounds = room / ranks;
        long dealt = rounds > (Long.MAX_VALUE - ranks) / count ? Long.MAX_VALUE : rounds * count + room % ranks;
        return Math.max(rank, dealt);
    }
}
