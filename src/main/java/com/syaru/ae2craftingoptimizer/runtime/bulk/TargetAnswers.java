package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.config.Actionable;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import java.util.Arrays;

/**
 * What a target says it takes of the keys of a copy (SIMULATE), each question asked once for as long as nothing goes into it;
 * and whether it refuses a copy, told by the key it took none of last ({@link BulkTargets#refused}).
 */
final class TargetAnswers {
    private final CopyInputs inputs;
    /** The target asked last, and per key for how much and what fits of it: true until something goes in. -1 for none. */
    private int about = -1;
    private long[] asked = new long[0];
    private long[] fits = new long[0];

    TargetAnswers(CopyInputs inputs) {
        this.inputs = inputs;
    }

    /** Something went in, or a push begins: every question is asked anew. */
    void forget() {
        about = -1;
    }

    /** What target {@code index} takes of {@code request} of key {@code key}. */
    long fit(BulkTargets targets, int index, int key, long request) {
        if (about != index) {
            about = index;
            if (asked.length < inputs.size()) {
                asked = new long[Math.max(inputs.size(), asked.length * 2)];
                fits = new long[asked.length];
            }
            Arrays.fill(asked, 0, inputs.size(), 0L);
        }
        if (asked[key] != request) {
            fits[key] = Math.max(0L, targets.target(index).insert(inputs.key(key), request, Actionable.SIMULATE));
            asked[key] = request;
        }
        return fits[key];
    }

    /** Whether the target asked last takes less than {@code need} of key {@code key}. */
    boolean lacks(int key, long need) {
        return fits[key] < need;
    }

    /** The first key the target asked last takes exactly {@code copies} copies of and no more, or -1. */
    int spentBy(long copies) {
        for (int key = 0; key < inputs.size(); key++) {
            if (fits[key] < asked[key] && fits[key] == copies * inputs.amount(key)) {
                return key;
            }
        }
        return -1;
    }

    /**
     * Whether target {@code index} still takes none of the key it took none of when it was asked last. A machine is asked for
     * all {@code ask} copies at once, as the chunk after it does.
     */
    boolean refusesAgain(BulkTargets targets, int index, long ask) {
        int key = inputs.indexOf(targets.refused(index));
        if (key < 0) {
            return false;
        }
        if (targets.brimful(index)) {
            boolean still = targets.noRoom(index, inputs.key(key));
            targets.refused(index, still ? inputs.key(key) : null, still);
            return still;
        }
        boolean all = targets.known(index) && inputs.sameType(key) == 1;
        return all ? fit(targets, index, key, inputs.request(key, ask, targets.rooms(index))) <= 0L
                : takesNone(targets, index, key);
    }

    /** AE2's {@code adapterAcceptsAll} for one copy: target {@code index} takes some of every key. What it refuses is kept. */
    boolean acceptsAny(BulkTargets targets, int index) {
        for (int key = 0; key < inputs.size(); key++) {
            if (takesNone(targets, index, key)) {
                targets.refused(index, inputs.key(key), false);
                return false;
            }
        }
        targets.refused(index, null, false);
        return true;
    }

    /** Whether target {@code index} takes no more of key {@code key}, so no further copy: it is asked of that first next time. */
    boolean full(BulkTargets targets, int index, int key) {
        if (targets.noRoom(index, inputs.key(key))) {
            return true;
        }
        boolean none = takesNone(targets, index, key);
        if (none) {
            targets.refused(index, inputs.key(key), false);
        }
        return none;
    }

    private boolean takesNone(BulkTargets targets, int index, int key) {
        boolean told = about == index && asked[key] > 0L && targets.known(index);
        return told ? fits[key] <= 0L : fit(targets, index, key, inputs.amount(key)) <= 0L;
    }
}
