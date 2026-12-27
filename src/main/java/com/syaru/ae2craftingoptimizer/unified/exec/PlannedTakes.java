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
 * of that kind. A slot the plan gave nothing chooses as AE2's CPU does. A
 * batch of the same choice is as many copies as the budget covers; the pushed copies are charged to it.
 */
final class PlannedTakes implements InputResolver.Rule {
    private final SlotBudget budget;
    private final IntArrayList slots = new IntArrayList();
    private final IntArrayList ids = new IntArrayList();
    private final LongArrayList amounts = new LongArrayList();
    private int slot;

    PlannedTakes(SlotBudget budget) {
        this.budget = budget;
    }

    @Override
    public void begin(IPatternDetails pattern) {
        slots.clear();
        ids.clear();
        amounts.clear();
    }

    @Override
    public void slot(int index) {
        slot = index;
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
        long uses = budget.uses(at, kind(id));
        return uses < 0L ? budget.left(at, id) : uses;
    }

    /** The keys that are {@code id} but for how far it is worn. */
    private static IntPredicate kind(int id) {
        AEKey key = id < 0 ? null : KeyIndex.GLOBAL.keyOf(id);
        return own -> own == id || key != null && key.getPrimaryKey().equals(KeyIndex.GLOBAL.keyOf(own).getPrimaryKey());
    }

    @Override
    public void took(AEKey key, int id, long amount) {
        slots.add(slot);
        ids.add(id);
        amounts.add(amount);
    }

    @Override
    public long copies(CopyInputs merged, long copies) {
        long most = copies;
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
        IntPredicate same = budget.uses(at, kind(id)) < 0L ? own -> own == id : kind(id);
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
            budget.charge(slots.getInt(row), ids.getInt(row), taken);
            budget.wear(slots.getInt(row), kind(ids.getInt(row)), taken);
        }
    }
}
