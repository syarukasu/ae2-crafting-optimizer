package com.syaru.ae2craftingoptimizer.runtime.bulk;

import com.syaru.ae2craftingoptimizer.v3.exec.RoundRobinShares;

/**
 * The copies of one bulk push ({@link ProviderBulk}) dealt over a provider's targets as AE2's push per copy deals
 * them: copy {@code j} to the target at rank {@code j mod m} among the {@code m} targets still taking copies, counted
 * from where the provider's round robin starts ({@link RoundRobinShares}). Each pass probes the targets once
 * ({@link TargetFill#chunk}) and deals the copies every target surely takes whole in its turn, each target's share in
 * one insert. Targets may share one space (two faces into one storage), so a pass gives the ranks up to a target no
 * more than that target alone holds ({@link RoundRobinShares#sharedBound}): what a target takes is then whole
 * whatever the targets before it took, and the copies pushed are exactly the first copies of AE2's deal. Where the
 * next copy does not fit its target whole, the target takes some of every key and the copy goes in, its remainder
 * queued (AE2's partial push: the provider is busy and the push ends), or it takes none of some key and leaves the
 * deal, the copy going to the next target, as AE2's push skips a target that does not accept it.
 */
final class FaceRounds {
    private static final int SIDES = 6;
    private final TargetFill fill;
    private final long[] rooms = new long[SIDES];
    /** The targets (bit per index) still in the deal. */
    private int active;
    /** The target of the last copy pushed, and of the copy before it; -1 for none. */
    private int last;
    private int before;
    /** The target of the insert begun last, also when it threw. */
    private int attempted;

    FaceRounds(TargetFill fill) {
        this.fill = fill;
    }

    /** A push over {@code count} targets begins: all of them in the deal, no copy pushed. */
    void begin(int count) {
        active = (1 << count) - 1;
        last = -1;
        before = -1;
        attempted = -1;
    }

    int last() {
        return last;
    }

    int attempted() {
        return attempted;
    }

    /** Inserts {@code copies} copies into target {@code target} as the last copies pushed so far. */
    void put(BulkPort port, BulkTargets targets, int target, long copies) {
        attempted = target;
        fill.insert(port, targets, target, copies);
        before = copies > 1L ? target : last;
        last = target;
    }

    /** An insert into target {@code target} begins. */
    void attempt(int target) {
        attempted = target;
    }

    /** Every copy of a deal is in: the last went into target {@code end}, the one before it into {@code previous}. */
    void ended(int end, int previous) {
        last = end;
        before = previous;
    }

    /** {@code copies} copies went into target {@code target} as the last copies pushed so far. */
    void took(int target, long copies) {
        if (copies > 0L) {
            before = copies > 1L ? target : last;
            last = target;
        }
    }

    /**
     * The targets that still take none of the key they took none of last leave the deal before it begins, as AE2's push passes
     * over each of them; whether any is left.
     */
    boolean leave(BulkTargets targets, long want) {
        for (int target = 0; target < targets.count(); target++) {
            if (fill.answers().refusesAgain(targets, target, want)) {
                active &= ~(1 << target);
            }
        }
        return active != 0;
    }

    /** Deals copies from target {@code from} on until the push holds {@code want}, the provider is busy or full. */
    void deal(BulkPort port, BulkTargets targets, int from, long want) {
        int next = from;
        while (next >= 0 && fill.done().delivered() < want && !port.aco$bulkBusy() && active != 0) {
            next = pass(port, targets, next, want - fill.done().delivered());
        }
    }

    /**
     * AE2's round robin index after the last copy pushed: where its push began to look, plus the targets it looked
     * at, the one it pushed into included. It began after the target of the copy before, or at the provider's index
     * for the first copy.
     */
    int rotation(int rotation, int count) {
        int scan = before < 0 ? Math.floorMod(rotation, count) : (before + 1) % count;
        return scan + Math.floorMod(last - scan, count) + 1;
    }

    /** One pass from target {@code from}; the target the next copy goes to, or -1 when the push ends. */
    private int pass(BulkPort port, BulkTargets targets, int from, long want) {
        int count = targets.count();
        int members = Integer.bitCount(active);
        int first = inDeal(from, count);
        long copies = bound(targets, first, want, members);
        return copies > 0L ? dealPass(port, targets, first, copies) : miss(port, targets, first);
    }

    /** The copies dealt from {@code first} that every target surely takes whole in its turn, at most {@code want}. */
    private long bound(BulkTargets targets, int first, long want, int members) {
        int count = targets.count();
        long copies = want;
        int target = first;
        for (int rank = 0; rank < members && copies > rank; rank++) {
            target = inDeal(target, count);
            rooms[target] = fill.chunk(targets, target, want, fill.seated(target));
            copies = Math.min(copies, RoundRobinShares.sharedBound(rooms[target], rank, members));
            target = (target + 1) % count;
        }
        return copies;
    }

    /** Each target's share of {@code copies} in one insert; the target the next copy goes to, -1 if busy. */
    private int dealPass(BulkPort port, BulkTargets targets, int first, long copies) {
        int count = targets.count();
        int members = Integer.bitCount(active);
        int previous = last;
        int target = first;
        for (int rank = 0; rank < members && rank < copies; rank++) {
            target = inDeal(target, count);
            put(port, targets, target, RoundRobinShares.shares(copies, rank, members));
            if (port.aco$bulkBusy()) {
                return -1;
            }
            target = (target + 1) % count;
        }
        last = ranked(first, (int) ((copies - 1L) % members), count);
        before = copies > 1L ? ranked(first, (int) ((copies - 2L) % members), count) : previous;
        return ranked(first, (int) (copies % members), count);
    }

    /** The next copy does not fit target {@code target} whole: AE2's partial push into it, or the target leaves. */
    private int miss(BulkPort port, BulkTargets targets, int target) {
        if (fill.answers().acceptsAny(targets, target)) {
            put(port, targets, target, 1L);
            return -1;
        }
        active &= ~(1 << target);
        return (target + 1) % targets.count();
    }

    /** The first target in the deal at or after {@code target}, cyclically. */
    private int inDeal(int target, int count) {
        int found = target;
        while ((active & 1 << found) == 0) {
            found = (found + 1) % count;
        }
        return found;
    }

    /** The target at rank {@code rank} in the deal counted from {@code first}. */
    private int ranked(int first, int rank, int count) {
        int target = first;
        for (int step = 0; step < rank; step++) {
            target = inDeal((target + 1) % count, count);
        }
        return target;
    }
}
