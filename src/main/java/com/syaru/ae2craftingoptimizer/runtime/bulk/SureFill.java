package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;

/**
 * Fills a machine that keeps every type of keys in places of its own ({@link BulkTargets#own}) in one go: what it takes of
 * each key, asked once for all copies, tells how many copies AE2's push per copy gets in, the last of them in part where
 * there is some room for every key but not for a whole copy. Nothing is asked again after them. Items that share the slots
 * are counted through slot by slot ({@link SlotPlan}).
 */
final class SureFill {
    /** The copies cannot be told: an answer is past the int an insert is counted by. */
    static final long UNTOLD = -1L;
    private static final int SIDES = 6;
    private final CopyInputs inputs;
    private final TargetAnswers answers;
    private final Handover done;
    private final SlotPlan[] plans = new SlotPlan[SIDES];
    private int emptied;
    private boolean inPart;

    SureFill(CopyInputs inputs, TargetAnswers answers, Handover done) {
        this.inputs = inputs;
        this.answers = answers;
        this.done = done;
    }

    CopyInputs inputs() {
        return inputs;
    }

    /** The key that finds no more room after the copies told last, or null. */
    AEKey emptied() {
        return emptied < 0 ? null : inputs.key(emptied);
    }

    /** Whether the last of the copies {@link #most} told goes in in part. */
    boolean inPart() {
        return inPart;
    }

    /** The copies target {@code index} takes, at most {@code want}, or {@link #UNTOLD}. */
    long most(BulkTargets targets, int index, long want) {
        boolean planned = sharing();
        long most = told(targets, index, 0, want);
        if (planned && most > 0L) {
            most = planned(targets, index, most);
        }
        if (most == 0L) {
            targets.refused(index, emptied(), false);
        }
        inPart = most > 0L && (planned && plans[index].inPart() || lacking(most));
        return most;
    }

    /**
     * {@link #most} for a copy with one key of each type, the first key only looked up in what the machine holds: what goes in
     * of it tells the rest ({@link #pour}).
     */
    long unasked(BulkTargets targets, int index, long want) {
        if (targets.noRoom(index, inputs.key(0))) {
            return 0L;
        }
        long most = told(targets, index, 1, want);
        if (most == 0L) {
            targets.refused(index, emptied(), false);
        }
        long copies = copies(targets.room(index, inputs.key(0)), 0);
        if (copies < most) {
            most = copies;
            emptied = 0;
        }
        return most > Integer.MAX_VALUE / inputs.amount(0) ? UNTOLD : most;
    }

    private long told(BulkTargets targets, int index, int from, long want) {
        long most = want;
        emptied = -1;
        for (int key = from; key < inputs.size() && most > 0L; key++) {
            long copies = slotted(key) ? Long.MAX_VALUE : told(targets, index, key, want * inputs.amount(key), want);
            if (copies < most || copies == most && emptied < 0 && answers.lacks(key, want * inputs.amount(key))) {
                most = copies;
                emptied = key;
            }
        }
        return most;
    }

    private long told(BulkTargets targets, int index, int key, long request, long want) {
        long fit = answers.fit(targets, index, key, request);
        if (fit >= request) {
            return want;
        }
        return fit == Integer.MAX_VALUE ? UNTOLD : copies(fit, key);
    }

    /** The copies {@code fit} of key {@code key} is for, the last of them in part if it is no whole one. */
    private long copies(long fit, int key) {
        long amount = inputs.amount(key);
        return fit / amount + (fit % amount == 0L ? 0L : 1L);
    }

    private long planned(BulkTargets targets, int index, long most) {
        if (plans[index] == null) {
            plans[index] = new SlotPlan();
        }
        SlotPlan plan = plans[index];
        long items = plan.plan(inputs, targets.slots(index), most);
        if (items >= 0L && plan.emptied() >= 0) {
            emptied = plan.emptied();
        }
        return items;
    }

    /** Whether there is less of some key's room than {@code copies} whole copies take. */
    private boolean lacking(long copies) {
        for (int key = 0; key < inputs.size(); key++) {
            if (!slotted(key) && answers.lacks(key, copies * inputs.amount(key))) {
                return true;
            }
        }
        return false;
    }

    /** Whether key {@code key} is an item that shares the slots with another of the copy. */
    private boolean slotted(int key) {
        return inputs.sameType(key) > 1 && inputs.key(key) instanceof AEItemKey;
    }

    private boolean sharing() {
        for (int key = 0; key < inputs.size(); key++) {
            if (slotted(key)) {
                return true;
            }
        }
        return false;
    }

    /** {@code copies} of those {@link #most} told for target {@code index}, each item into the slots AE2 puts it into. */
    void put(BulkPort port, BulkTargets targets, int index, long copies) {
        if (sharing() && plans[index].copies() != copies) {
            plans[index].plan(inputs, targets.slots(index), copies);
        }
        opened(targets, index, copies);
        for (int key = 0; key < inputs.size(); key++) {
            insert(port, targets, index, key, copies);
        }
        done.end(index, copies);
    }

    /**
     * Up to {@code most} copies ({@link #unasked}) into target {@code index}, one insert per key; the copies that went in. The
     * first key was not asked about: what goes in of it tells the copies, the last of them in part where it is no whole one.
     */
    long pour(BulkPort port, BulkTargets targets, int index, long most) {
        opened(targets, index, most);
        done.key(0);
        long need = most * inputs.amount(0);
        long got = Math.max(0L, targets.target(index).insert(inputs.key(0), need, Actionable.MODULATE));
        long copies = copies(got, 0);
        done.begin(copies);
        queue(port, targets, index, 0, copies * inputs.amount(0) - got);
        for (int key = 1; key < inputs.size() && copies > 0L; key++) {
            insert(port, targets, index, key, copies);
        }
        done.end(index, copies);
        targets.refused(index, got < need ? inputs.key(0) : emptied(), false);
        return copies;
    }

    private void opened(BulkTargets targets, int index, long copies) {
        answers.forget();
        targets.filled(index);
        done.begin(copies);
    }

    private void insert(BulkPort port, BulkTargets targets, int index, int key, long copies) {
        done.key(key);
        long need = copies * inputs.amount(key);
        PatternProviderTarget target = targets.target(index);
        long went = slotted(key) ? plans[index].fill(key, (AEItemKey) inputs.key(key))
                : target.insert(inputs.key(key), need, Actionable.MODULATE);
        queue(port, targets, index, key, need - Math.max(0L, went));
    }

    private void queue(BulkPort port, BulkTargets targets, int index, int key, long left) {
        if (left > 0L) {
            port.aco$bulkQueue(inputs.key(key), left, targets.side(index));
        }
    }
}
