package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;

/**
 * A CPU's items outside its job: {@code owed}, the plan's network items the job has not drawn yet (the
 * job draws them as its tasks need them), and {@code leftovers}, what an ending job could not store,
 * moved on to the {@link ReturnStore} in the same tick. Also the stamp of the CPU's saved state when it
 * was last marked dirty.
 */
public final class SlotTables {
    private final BigCountTable leftovers = new BigCountTable();
    private final BigCountTable owed = new BigCountTable();
    private long marked;

    public BigCountTable leftovers() {
        return leftovers;
    }

    public BigCountTable owed() {
        return owed;
    }

    /** Records {@code stamp}; true when it differs from the last one (the CPU must be marked dirty). */
    boolean remark(long stamp) {
        boolean changed = stamp != marked;
        marked = stamp;
        return changed;
    }
}
