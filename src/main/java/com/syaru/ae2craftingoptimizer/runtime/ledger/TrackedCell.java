package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.stacks.AEKey;

/** A storage cell whose contents change only through its own MODULATE insert and extract. */
public interface TrackedCell {
    State aco$trackState();

    /** What the cell's {@code getAvailableStacks} would report for {@code key}; 0 when absent. */
    long aco$listedAmount(AEKey key);

    /**
     * What the cell's {@code getAvailableStacks} leaves in a listing for {@code key} that already held
     * {@code listed} before the cell listed: AE2's basic cells add their row with a plain 64-bit add.
     */
    default long aco$listInto(long listed, AEKey key) {
        return listed + aco$listedAmount(key);
    }

    /** The object that actually stores the rows; two cells sharing it cannot be tracked separately. */
    Object aco$storeIdentity();

    /**
     * Change journal of one tracked cell ({@link KeyJournal}): the ledger of the grid the cell is mounted in
     * reads it, and so does every storage bus that lists the cell directly. A reader beyond the eighth evicts
     * the oldest.
     */
    final class State extends KeyJournal {
        private static final int MAX_READERS = 8;

        public State() {
            super(MAX_READERS);
        }
    }
}
