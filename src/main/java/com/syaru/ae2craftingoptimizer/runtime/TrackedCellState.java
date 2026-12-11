package com.syaru.ae2craftingoptimizer.runtime;

/**
 * Change journal of one tracked cell ({@link KeyJournal}): the ledger of the grid the cell is mounted in
 * reads it, and so does every storage bus that lists the cell directly. A reader beyond the eighth evicts
 * the oldest.
 */
public final class TrackedCellState extends KeyJournal {
    private static final int MAX_READERS = 8;

    public TrackedCellState() {
        super(MAX_READERS);
    }
}
