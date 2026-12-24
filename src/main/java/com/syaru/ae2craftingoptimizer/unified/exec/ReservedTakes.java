package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import it.unimi.dsi.fastutil.ints.IntArrayList;

/**
 * Keeps a slow-lane copy's choice off what the job's unfinished tasks still need ({@link JobNeeds}), as the plan
 * meant it: a key that the job crafts or holds for one slot is not taken first by another slot that could take
 * something else, so no task waits for ever on a key a substitute took. A slot takes a key in one of three ways.
 * Its primary input, when it offers no other key, it takes as AE2 does. Its primary input, when it offers others,
 * it takes only beyond what the slots that take that key alone still need. Any other key (a substitute, or a
 * fuzzy variant) it takes only beyond what every other task's slot that takes that key first still needs. The
 * pattern's own slots reserve only what they take alone, its later slots in this copy counting as taken. A slot
 * none of whose other inputs the job has or can still have takes the key as the plan meant, up to what the copy
 * gives back of it. A batch of the same choice is as many copies as leave those needs whole, for every key the copy
 * took in one of the two kept ways.
 */
final class ReservedTakes implements InputResolver.Rule {
    private final JobNeeds needs;
    private final KeptKeys kept = new KeptKeys();
    /** The input slots of the pattern being chosen. */
    private IPatternDetails.IInput[] inputs = new IPatternDetails.IInput[0];
    private int slot;

    ReservedTakes(JobNeeds needs) {
        this.needs = needs;
    }

    /** Whether a slot of {@code possible} takes only {@code primary}. */
    static boolean alone(GenericStack[] possible, AEKey primary) {
        for (GenericStack stack : possible) {
            if (!primary.equals(stack.what())) {
                return false;
            }
        }
        return true;
    }

    /** Whether {@code possible} lists {@code key}. */
    static boolean lists(GenericStack[] possible, AEKey key) {
        for (GenericStack stack : possible) {
            if (key.equals(stack.what())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void begin(IPatternDetails pattern) {
        inputs = pattern.getInputs();
        needs.begin(pattern);
        kept.clear();
    }

    @Override
    public void slot(int index) {
        slot = index;
    }

    /**
     * How much of {@code key} (id {@code id}) the current slot may still take, by the way it takes it, the copy
     * having taken {@code taken} of it in its slots before.
     */
    @Override
    public long room(AEKey key, int id, long taken) {
        GenericStack[] possible = inputs[slot].getPossibleInputs();
        boolean first = key.equals(possible[0].what());
        if (first && alone(possible, key) || !needs.reserves(id)) {
            return Long.MAX_VALUE;
        }
        long thisCopy = KeyNeeds.sum(taken, later(key));
        long room = needs.room(id, first, thisCopy);
        return elsewhere(possible, key) ? room : Math.max(room, needs.given(id) - thisCopy);
    }

    /**
     * Whether the job has or can still have another of the slot's inputs than {@code key}: then the slot waits for it
     * rather than take from another task's need. Else the plan meant the slot to take {@code key}, and a copy that
     * gives back at least what it takes leaves the needs no worse, however short they are.
     */
    private boolean elsewhere(GenericStack[] possible, AEKey key) {
        for (GenericStack stack : possible) {
            if (!key.equals(stack.what()) && needs.obtainable(KeyIndex.GLOBAL.lookup(stack.what()))) {
                return true;
            }
        }
        return false;
    }

    /** What the copy's slots after the current one that take only {@code key} take of it. */
    private long later(AEKey key) {
        long total = 0L;
        for (int s = slot + 1; s < inputs.length; s++) {
            GenericStack[] possible = inputs[s].getPossibleInputs();
            boolean counts = possible.length > 0 && key.equals(possible[0].what()) && alone(possible, key);
            total = counts ? KeyNeeds.sum(total,
                    AmountMath.saturatingMultiply(inputs[s].getMultiplier(), possible[0].amount())) : total;
        }
        return total;
    }

    @Override
    public void took(AEKey key, int id, long amount) {
        GenericStack[] possible = inputs[slot].getPossibleInputs();
        boolean first = key.equals(possible[0].what());
        if (first && alone(possible, key) || !needs.reserves(id)) {
            return;
        }
        kept.took(id, first, !elsewhere(possible, key));
    }

    /** At most {@code copies} copies of the choice {@code merged}, as many as leave the needs whole. */
    @Override
    public long copies(CopyInputs merged, long copies) {
        long most = copies;
        for (int i = 0; i < kept.size(true) && most > 0L; i++) {
            most = copies(kept.id(true, i), true, merged, most);
        }
        for (int i = 0; i < kept.size(false) && most > 0L; i++) {
            most = copies(kept.id(false, i), false, merged, most);
        }
        return most;
    }

    @Override
    public void pushed(long copies) {
        // the needs are read anew from the tasks' counts at each question
    }

    private long copies(int id, boolean onlyAlone, CopyInputs merged, long most) {
        long each = amount(merged, id);
        boolean gives = kept.asMeant(id) && each <= needs.given(id);
        return gives ? most : needs.copies(id, onlyAlone, each, most);
    }

    private static long amount(CopyInputs merged, int id) {
        return merged.amount(merged.indexOfId(id));
    }

    /**
     * The keys one slow-lane copy took in a way {@link ReservedTakes} keeps off the job's needs: as a choice's primary
     * input, as a substitute, and of these the ones the slot could never have had otherwise (taken as the plan meant).
     */
    private static final class KeptKeys {
        private final IntArrayList chosen = new IntArrayList();
        private final IntArrayList substituted = new IntArrayList();
        private final IntArrayList giving = new IntArrayList();

        void clear() {
            chosen.clear();
            substituted.clear();
            giving.clear();
        }

        /** The copy took key {@code id} as a choice's primary input ({@code first}) or as a substitute. */
        void took(int id, boolean first, boolean asMeant) {
            add(first ? chosen : substituted, id);
            if (asMeant) {
                add(giving, id);
            }
        }

        int size(boolean first) {
            return (first ? chosen : substituted).size();
        }

        int id(boolean first, int index) {
            return (first ? chosen : substituted).getInt(index);
        }

        boolean asMeant(int id) {
            return giving.contains(id);
        }

        private static void add(IntArrayList kept, int id) {
            if (!kept.contains(id)) {
                kept.add(id);
            }
        }
    }
}
