package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.job.SlotBudget;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;

/**
 * Keeps a slow-lane copy's slots to what the task's plan gave them ({@link SlotBudget}): a slot takes a key, in AE2's
 * order, only up to what the plan left it of that key, so the crafts that run first never take a key the plan gave
 * another slot, whichever key the job holds when they run. A slot the plan gave nothing chooses as AE2's CPU does. A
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
        long left = budget.left(slot, id);
        for (int row = 0; row < slots.size(); row++) {
            if (slots.getInt(row) == slot && ids.getInt(row) == id) {
                left -= amounts.getLong(row);
            }
        }
        return Math.max(0L, left);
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
                most = Math.min(most, budget.left(at, ids.getInt(row)) / perCopy(at, ids.getInt(row)));
            }
        }
        return most;
    }

    /** What one copy takes of key {@code id} in slot {@code at}. */
    private long perCopy(int at, int id) {
        long total = 0L;
        for (int row = 0; row < slots.size(); row++) {
            if (slots.getInt(row) == at && ids.getInt(row) == id) {
                total += amounts.getLong(row);
            }
        }
        return total;
    }

    @Override
    public void pushed(long copies) {
        for (int row = 0; row < slots.size(); row++) {
            budget.charge(slots.getInt(row), ids.getInt(row), AmountMath.saturatingMultiply(amounts.getLong(row), copies));
        }
    }
}
