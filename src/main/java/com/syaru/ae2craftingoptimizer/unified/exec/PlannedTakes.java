package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.SlotBudget;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.function.IntPredicate;

/**
 * Keeps a slow-lane copy's slots to what the task's plan gave them ({@link SlotBudget}): a slot takes a key, in AE2's
 * order, only up to what the plan left it of that key, so the crafts that run first never take a key the plan gave
 * another slot, whichever key the job holds when they run; a tool that comes back worn, as often as the plan has it take one
 * of that kind. A tool slot takes any of its kind, as the plan counted its uses and cannot tell which of them the job will
 * hold, but for what the plan gave the task's other slots and the job's other tasks of that very key (of another task, what
 * its crafts left do not give back: {@link TakeRules#kept}); a choice that takes a key others were planned
 * to take too holds for one copy, as what it may take changes with every copy. A slot the plan gave nothing chooses as AE2's CPU does. A batch of the same choice is as
 * many copies as the budget covers; the pushed copies are charged to it.
 */
final class PlannedTakes implements InputResolver.Rule {
    private final SlotBudget budget;
    private final IntArrayList slots = new IntArrayList();
    private final IntArrayList ids = new IntArrayList();
    private final LongArrayList amounts = new LongArrayList();
    private int slot;
    /**
     * Whether a slot took a key it leaves other slots some of ({@link InputResolver.Rule#kept}): what it may take changes
     * with every copy, so the choice holds for one copy only. Else the copies are as many as the budget and the stock cover.
     */
    private boolean shared;

    PlannedTakes(SlotBudget budget) {
        this.budget = budget;
    }

    @Override
    public void begin(IPatternDetails pattern) {
        slots.clear();
        ids.clear();
        amounts.clear();
        shared = false;
    }

    @Override
    public void slot(int index) {
        slot = index;
    }

    /**
     * What the plan gave the task's other slots of key {@code id} itself, but what they took of it in this copy, where the
     * current slot would take {@code id} as another key of its kind: a slot that takes a kind never takes the key another
     * slot was planned to take (a fresh tool the other slot needs, while a worn one would do).
     */
    @Override
    public long kept(int id) {
        if (!borrows(id)) {
            return 0L;
        }
        long kept = budget.others(slot, id);
        for (int row = 0; row < slots.size(); row++) {
            if (slots.getInt(row) != slot && ids.getInt(row) == id) {
                kept -= amounts.getLong(row);
            }
        }
        return Math.max(0L, kept);
    }

    /**
     * Whether the current slot would take {@code id} beyond the items the plan gave it: as another key of its kind, or as a
     * tool, whose uses the plan counted, not which items go to it.
     */
    boolean borrows(int id) {
        return budget.holds(slot) && (budget.wears(slot) || !budget.gave(slot, id));
    }

    /** Whether the current slot would take {@code id} as another key of its kind than the plan gave it. */
    boolean foreign(int id) {
        return budget.holds(slot) && !budget.gave(slot, id);
    }

    /** What the plan gave slot {@code at} of key {@code id} itself (not as a tool), still left. */
    private long items(int at, int id) {
        return Math.max(0L, budget.others(-1, id) - budget.others(at, id));
    }

    /** What the plan gave the task's slots of key {@code id} itself, still left. */
    long planned(int id) {
        return budget.others(-1, id);
    }

    /**
     * What the plan gave the slots of {@code details}, the task's pattern, of key {@code id} where it is not their own key
     * (a substitute, another key of their kind; items, not a tool's uses), still left.
     */
    long borrowed(IPatternDetails details, int id) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        IPatternDetails.IInput[] inputs = details.getInputs();
        long left = 0L;
        for (int at = 0; at < inputs.length; at++) {
            long more = inputs[at].getPossibleInputs()[0].what().equals(key) ? 0L : items(at, id);
            left = more > Long.MAX_VALUE - left ? Long.MAX_VALUE : left + more;
        }
        return left;
    }

    @Override
    public long room(AEKey key, int id, long taken) {
        if (!budget.holds(slot)) {
            return Long.MAX_VALUE;
        }
        return Math.max(0L, left(slot, id) - perCopy(slot, id));
    }

    /** What the plan left slot {@code at} of key {@code id}, or of its kind of tool. */
    private long left(int at, int id) {
        return budget.left(at, same(at, id));
    }

    /** The keys slot {@code at} counts as {@code id}: its kind where the slot wears a tool, else the key itself. */
    private IntPredicate same(int at, int id) {
        return budget.wears(at) ? kind(id) : own -> own == id;
    }

    /** The keys that are {@code id} but for how worn or how filled it is. */
    private static IntPredicate kind(int id) {
        AEKey key = id < 0 ? null : KeyIndex.GLOBAL.keyOf(id);
        return own -> own == id || key != null && key.getPrimaryKey().equals(KeyIndex.GLOBAL.keyOf(own).getPrimaryKey());
    }

    /** The current slot took a key it leaves other slots some of: the choice holds for one copy. */
    void share() {
        shared = true;
    }

    @Override
    public void took(AEKey key, int id, long amount) {
        slots.add(slot);
        ids.add(id);
        amounts.add(amount);
    }

    @Override
    public long copies(CopyInputs merged, long copies) {
        long most = shared ? Math.min(1L, copies) : copies;
        for (int row = 0; row < slots.size() && most > 0L; row++) {
            int at = slots.getInt(row);
            if (budget.holds(at)) {
                most = Math.min(most, left(at, ids.getInt(row)) / perCopy(at, ids.getInt(row)));
            }
        }
        return most;
    }

    /** What one copy takes of key {@code id}, or of its kind of tool, in slot {@code at}. */
    private long perCopy(int at, int id) {
        IntPredicate same = same(at, id);
        long total = 0L;
        for (int row = 0; row < slots.size(); row++) {
            if (slots.getInt(row) == at && same.test(ids.getInt(row))) {
                total += amounts.getLong(row);
            }
        }
        return total;
    }

    @Override
    public void pushed(long copies) {
        for (int row = 0; row < slots.size(); row++) {
            long taken = AmountMath.saturatingMultiply(amounts.getLong(row), copies);
            budget.charge(slots.getInt(row), same(slots.getInt(row), ids.getInt(row)), taken);
        }
    }
}
