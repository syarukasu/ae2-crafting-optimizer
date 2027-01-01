package com.syaru.ae2craftingoptimizer.runtime.bulk;

import java.util.Arrays;

/**
 * The copies of one bulk push over machines that each keep what they are given to themselves ({@link BulkTargets#own}),
 * dealt before any goes in. Each machine is asked once per key when its first turn comes and tells how many copies it takes
 * ({@link SureFill#most}); the turns are then counted out as AE2's push per copy takes them: round and round from the
 * provider's round robin index, past the machines that are full, up to the first copy that goes in in part, which leaves the
 * provider busy. Every machine gets its share in one insert per key.
 */
final class SureDeal {
    private static final int SIDES = 6;
    private final SureFill fill;
    private final TargetAnswers answers;
    private final FaceRounds rounds;
    private final Share[] shares = new Share[SIDES];
    /** The targets of the last copy dealt and of the one before it; -1 for none. */
    private int last;
    private int before;

    SureDeal(SureFill fill, TargetAnswers answers, FaceRounds rounds) {
        this.fill = fill;
        this.answers = answers;
        this.rounds = rounds;
        Arrays.setAll(shares, target -> new Share());
    }

    /** Deals up to {@code want} copies from target {@code from} on; the copies dealt, or {@link SureFill#UNTOLD}. */
    long deal(BulkTargets targets, int from, long want) {
        last = -1;
        before = -1;
        for (Share share : shares) {
            share.clear();
        }
        if (alone(targets)) {
            shares[0].dealt = answers.refusesAgain(targets, 0, want) ? 0L : fill.unasked(targets, 0, want);
            return shares[0].dealt;
        }
        long dealt = first(targets, from, want);
        long more = dealt;
        while (more > 0L && dealt < want && !busy()) {
            more = rounds(targets.count(), want - dealt);
            dealt += more;
        }
        return dealt;
    }

    /** One machine and one key of each type: what goes in of the first key tells the copies. */
    private boolean alone(BulkTargets targets) {
        return targets.count() == 1 && fill.inputs().onePerType();
    }

    /** The first turn of every target, as far as the copies go. */
    private long first(BulkTargets targets, int from, long want) {
        int count = targets.count();
        long dealt = 0L;
        for (int i = 0; i < count && dealt < want && !busy(); i++) {
            int target = (from + i) % count;
            long takes = answers.refusesAgain(targets, target, want) ? 0L : fill.most(targets, target, want);
            if (takes == SureFill.UNTOLD) {
                return takes;
            }
            if (takes > 0L) {
                shares[target].takes(takes, fill);
                give(target, 1L);
                dealt++;
            }
        }
        return dealt;
    }

    /** Whole rounds over the targets that take more, or one turn each where not all of them take a whole copy more. */
    private long rounds(int count, long left) {
        int members = 0;
        long whole = Long.MAX_VALUE;
        for (int target = 0; target < count; target++) {
            if (shares[target].left() > 0L) {
                members++;
                whole = Math.min(whole, shares[target].whole());
            }
        }
        return members == 0 ? 0L : turns(count, left, members, Math.max(1L, Math.min(whole, left / members)));
    }

    private long turns(int count, long left, int members, long each) {
        int start = last + 1;
        long dealt = 0L;
        for (int i = 0; i < count && dealt < left && !busy(); i++) {
            int target = (start + i) % count;
            if (shares[target].left() > 0L) {
                give(target, each);
                dealt += each;
            }
        }
        before = members == 1 && each > 1L ? last : before;
        return dealt;
    }

    private void give(int target, long copies) {
        shares[target].dealt += copies;
        before = last;
        last = target;
    }

    /** Whether the last copy dealt goes in in part: AE2 then pushes no more. */
    private boolean busy() {
        return last >= 0 && shares[last].part && shares[last].left() == 0L;
    }

    /** Puts every share in, the target of the last copy, which may go in in part, after the others. */
    void put(BulkPort port, BulkTargets targets) {
        if (alone(targets)) {
            rounds.attempt(0);
            rounds.took(0, fill.pour(port, targets, 0, shares[0].dealt));
            return;
        }
        for (int i = 1; i <= targets.count(); i++) {
            int target = (last + i) % targets.count();
            if (shares[target].dealt > 0L && !put(port, targets, target)) {
                return;
            }
        }
        rounds.ended(last, before);
    }

    /** Puts target {@code target}'s share in; whether the provider takes more. */
    private boolean put(BulkPort port, BulkTargets targets, int target) {
        Share share = shares[target];
        rounds.attempt(target);
        fill.put(port, targets, target, share.dealt);
        rounds.took(target, share.dealt);
        targets.refused(target, share.left() == 0L ? share.emptied : null, false);
        return target == last || !port.aco$bulkBusy();
    }
}
