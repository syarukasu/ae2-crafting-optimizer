package com.syaru.ae2craftingoptimizer.api;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.TrackedCellState;

/** A storage cell whose contents change only through its own MODULATE insert and extract. */
public interface TrackedCell {
    TrackedCellState aco$trackState();

    /** What the cell's {@code getAvailableStacks} would report for {@code key}; 0 when absent. */
    long aco$listedAmount(AEKey key);

    /** The object that actually stores the rows; two cells sharing it cannot be tracked separately. */
    Object aco$storeIdentity();
}
